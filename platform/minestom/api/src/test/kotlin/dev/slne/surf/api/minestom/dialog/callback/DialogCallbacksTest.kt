package dev.slne.surf.api.minestom.dialog.callback

import net.kyori.adventure.key.Key
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.Player
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@EnvTest
class DialogCallbacksTest {

    @Test
    fun `registering many callbacks does not rescan the registry`() {
        val keys = ArrayList<Key>(REGISTRATIONS)

        try {
            assertTimeoutPreemptively(BUDGET) {
                repeat(REGISTRATIONS) { keys += DialogCallbacks.register { } }
            }
        } finally {
            unregisterAll(keys)
        }
    }

    @Test
    fun `a foreign key is ignored without scanning the registry`(env: Env) {
        assertDispatchStaysCheap(env.createPlayer(), Key.key("foreign", "click"))
    }

    @Test
    fun `an unknown surf key is looked up without scanning the registry`(env: Env) {
        assertDispatchStaysCheap(env.createPlayer(), Key.key("surf_dialog_callback", "absent"))
    }

    @Test
    fun `an expired callback does not run and is removed`(env: Env) {
        val player = env.createPlayer()
        var ran = false
        val key = DialogCallbacks.register(DialogCallbackOptions(lifetime = 1.milliseconds)) {
            ran = true
        }

        Thread.sleep(EXPIRY_WAIT_MILLIS)

        assertFalse(DialogCallbacks.dispatch(player, key, null))
        assertFalse(ran)
        assertFalse(DialogCallbacks.unregister(key))
    }

    @Test
    fun `registering purges the callbacks that expired`() {
        val expired = DialogCallbacks.register(DialogCallbackOptions(lifetime = 1.milliseconds)) { }

        Thread.sleep(EXPIRY_WAIT_MILLIS)
        val live = DialogCallbacks.register { }

        assertFalse(DialogCallbacks.unregister(expired))
        assertTrue(DialogCallbacks.unregister(live))
    }

    @Test
    fun `a single use callback runs once under concurrent clicks`(env: Env) {
        val player = env.createPlayer()
        val runs = AtomicInteger()
        val key = DialogCallbacks.register { runs.incrementAndGet() }
        val start = CountDownLatch(1)

        val clicks = List(CONCURRENT_THREADS) {
            thread {
                start.await()
                DialogCallbacks.dispatch(player, key, null)
            }
        }
        start.countDown()
        for (click in clicks) click.join()

        assertEquals(1, runs.get())
        assertFalse(DialogCallbacks.unregister(key))
    }

    @Test
    fun `a registration is unregistered exactly once under concurrent calls`() {
        val key = DialogCallbacks.register { }
        val start = CountDownLatch(1)
        val removals = AtomicInteger()

        val callers = List(CONCURRENT_THREADS) {
            thread {
                start.await()
                if (DialogCallbacks.unregister(key)) {
                    removals.incrementAndGet()
                }
            }
        }
        start.countDown()
        for (caller in callers) {
            caller.join()
        }

        assertEquals(1, removals.get())
    }

    private fun assertDispatchStaysCheap(player: Player, key: Key) {
        val registered = List(REGISTRATIONS) { DialogCallbacks.register { } }

        try {
            assertTimeoutPreemptively(BUDGET) {
                repeat(REGISTRATIONS) { assertFalse(DialogCallbacks.dispatch(player, key, null)) }
            }
        } finally {
            unregisterAll(registered)
        }
    }

    private fun unregisterAll(keys: List<Key>) {
        for (key in keys) DialogCallbacks.unregister(key)
    }

    private fun Env.createPlayer(): Player = createPlayer(createFlatInstance(), Pos.ZERO)

    private companion object {
        const val REGISTRATIONS = 20_000
        const val CONCURRENT_THREADS = 8
        const val EXPIRY_WAIT_MILLIS = 20L

        val BUDGET: Duration = Duration.ofSeconds(2)
    }
}
