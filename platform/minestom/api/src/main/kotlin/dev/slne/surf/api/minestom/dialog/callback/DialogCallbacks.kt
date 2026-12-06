package dev.slne.surf.api.minestom.dialog.callback

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.key.Key
import net.kyori.adventure.nbt.BinaryTag
import net.kyori.adventure.nbt.CompoundBinaryTag
import net.minestom.server.dialog.DialogAction
import net.minestom.server.entity.Player
import org.jetbrains.annotations.ApiStatus
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListSet
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sign

/**
 * Registry of server-side callbacks triggered by custom dialog actions.
 *
 * Each registration is bound to a random action key and expires after the use count or lifetime of
 * its [DialogCallbackOptions]. The registry is thread-safe.
 *
 * Lookup is keyed, and [dispatch] ignores keys outside the registry's namespace without touching
 * it. A deadline-ordered index lets [register] and [dispatch] purge expired registrations in
 * proportion to the number purged. A registration that is consumed, unregistered or purged leaves
 * the index at the same time as the registry.
 */
object DialogCallbacks {
    private const val NAMESPACE = "surf_dialog_callback"

    private val registrations = ConcurrentHashMap<Key, Registration>()
    private val expirations = ConcurrentSkipListSet<Registration>()

    /**
     * Registers [callback] under [options] and returns the custom action key that triggers it.
     */
    fun register(
        options: DialogCallbackOptions = DialogCallbackOptions.DEFAULT,
        callback: (DialogCallbackContext) -> Unit,
    ): Key {
        purgeExpired()

        val key = Key.key(NAMESPACE, UUID.randomUUID().toString())
        val registration = Registration(key, options, callback)
        registrations[key] = registration
        expirations.add(registration)

        return key
    }

    /**
     * Registers [callback] under [options] and returns the custom action that triggers it.
     */
    fun action(
        options: DialogCallbackOptions = DialogCallbackOptions.DEFAULT,
        callback: (DialogCallbackContext) -> Unit,
    ): DialogAction = DialogAction.Custom(register(options, callback), null)

    /**
     * Registers [callback] under [options] and returns the custom action that triggers it with the
     * dialog's input values.
     *
     * Unlike [action], the client sends the input values back, merged with [additions].
     */
    fun dynamicAction(
        options: DialogCallbackOptions = DialogCallbackOptions.DEFAULT,
        additions: CompoundBinaryTag? = null,
        callback: (DialogCallbackContext) -> Unit,
    ): DialogAction = DialogAction.DynamicCustom(register(options, callback), additions)

    /**
     * Removes the callback registered under [key].
     *
     * @return whether a callback was registered under [key]
     */
    fun unregister(key: Key): Boolean {
        val registration = registrations.remove(key) ?: return false
        expirations.remove(registration)

        return true
    }

    /**
     * Runs the callback registered under [key] with [player] and [payload], consuming one use.
     *
     * @return `false` when no callback is registered under [key] or it has expired or run out of
     * uses
     */
    @ApiStatus.Internal
    @InternalSurfApi
    fun dispatch(player: Player, key: Key, payload: BinaryTag?): Boolean {
        if (key.namespace() != NAMESPACE) return false

        purgeExpired()

        val registration = registrations[key] ?: return false

        if (!registration.tryConsume()) {
            discard(registration)

            return false
        }

        if (registration.isExhausted) {
            discard(registration)
        }

        registration.callback(DialogCallbackContext(player, payload))

        return true
    }

    private fun discard(registration: Registration) {
        registrations.remove(registration.key, registration)
        expirations.remove(registration)
    }

    private fun purgeExpired() {
        while (true) {
            val oldest = expirations.firstOrNull() ?: return
            if (!oldest.isExpired) return

            discard(oldest)
        }
    }

    private class Registration(
        val key: Key,
        options: DialogCallbackOptions,
        val callback: (DialogCallbackContext) -> Unit,
    ) : Comparable<Registration> {
        private val expiresAt = System.nanoTime() + options.lifetime
            .inWholeNanoseconds
            .coerceAtMost(MAX_LIFETIME_NANOS)
        private val remainingUses = AtomicInteger(options.uses)

        val isExpired get() = System.nanoTime() - expiresAt >= 0
        val isExhausted get() = remainingUses.get() == 0

        companion object {
            /**
             * Caps every deadline so that the difference of two deadlines never overflows a `Long`.
             */
            private const val MAX_LIFETIME_NANOS = Long.MAX_VALUE / 4
        }

        override fun compareTo(other: Registration): Int {
            val byDeadline = (expiresAt - other.expiresAt).sign
            if (byDeadline != 0) return byDeadline

            return key.compareTo(other.key)
        }

        fun tryConsume(): Boolean {
            if (isExpired) return false

            while (true) {
                val remaining = remainingUses.get()
                if (remaining == DialogCallbackOptions.UNLIMITED_USES) return true
                if (remaining <= 0) return false
                if (remainingUses.compareAndSet(remaining, remaining - 1)) return true
            }
        }
    }
}
