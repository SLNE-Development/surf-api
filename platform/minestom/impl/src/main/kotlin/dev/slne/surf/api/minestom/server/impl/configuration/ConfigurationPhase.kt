package dev.slne.surf.api.minestom.server.impl.configuration

import dev.slne.surf.api.minestom.extension.ConnectionManager
import dev.slne.surf.api.minestom.server.configuration.ConfigurationContext
import dev.slne.surf.api.minestom.server.configuration.ConfigurationTask
import dev.slne.surf.api.minestom.server.configuration.ConfigurationTaskId
import dev.slne.surf.api.minestom.server.impl.mixin.duck.ConnectionManagerDuck
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import net.minestom.server.entity.Player
import net.minestom.server.event.Event
import net.minestom.server.event.EventNode
import net.minestom.server.property.ServerProperties
import org.jetbrains.annotations.Blocking

/**
 * Runs the configuration phase as an ordered list of steps ([ConfigurationTask]s).
 *
 * `ConnectionManagerMixin` hands `ConnectionManager#doConfiguration` over to
 * [ConfigurationPhaseHook] while the phase is installed; otherwise Minestom runs its own
 * configuration phase.
 */
internal object ConfigurationPhase {
    private val LOGGER = ComponentLogger.logger()

    @Volatile
    private var tasks: List<Pair<ConfigurationTaskId, ConfigurationTask>>? = null

    /**
     * Installs the listeners of the steps in [tasks], then activates the phase. Until then, [run]
     * defers to Minestom.
     */
    internal fun install(
        tasks: List<Pair<ConfigurationTaskId, ConfigurationTask>>,
        node: EventNode<Event>,
    ) {
        for ((_, task) in tasks) {
            task.install(node)
        }

        this.tasks = tasks
    }

    /**
     * Deactivates the phase; Minestom runs its own configuration phase again.
     */
    internal fun uninstall() {
        tasks = null
    }

    /**
     * Removes [player] from the connection manager's keep-alive set.
     */
    fun stopKeepAlive(player: Player) {
        ConnectionManager.duck().`surf$keepAlivePlayers`().remove(player)
    }

    /**
     * Runs the configuration phase of [player] in place of Minestom's, on the virtual
     * configuration thread Minestom started for the player.
     *
     * A failing step is logged and its exception propagates to Minestom.
     *
     * @return `false` when the phase is not installed and Minestom has to run its own
     */
    @Blocking
    internal fun run(
        manager: ConnectionManagerDuck,
        player: Player,
        isFirstConfig: Boolean,
    ): Boolean {
        val tasks = tasks ?: return false

        configure(manager, player, isFirstConfig, tasks)

        return true
    }

    @Blocking
    private fun configure(
        manager: ConnectionManagerDuck,
        player: Player,
        isFirstConfig: Boolean,
        tasks: List<Pair<ConfigurationTaskId, ConfigurationTask>>,
    ) {
        check(ServerProperties.INSIDE_TEST.get() || Thread.currentThread().isVirtual) {
            "The configuration must run on a virtual thread"
        }

        if (isFirstConfig) {
            manager.`surf$configurationPlayers`().add(player)
            manager.`surf$keepAlivePlayers`().add(player)

            player.refreshKeepAlive(System.nanoTime())
            player.refreshAnswerKeepAlive(true)
        }

        val context = ConfigurationContext(player, isFirstConfig)

        for ((id, task) in tasks) {
            if (!player.isOnline) return

            try {
                task.run(context)
            } catch (failure: Throwable) {
                LOGGER.error("Configuration step '{}' failed for {}", id, player.username, failure)
                throw failure
            }
        }
    }
}

@Suppress("CAST_NEVER_SUCCEEDS", "NOTHING_TO_INLINE")
private inline fun net.minestom.server.network.ConnectionManager.duck(): ConnectionManagerDuck {
    return this as ConnectionManagerDuck
}

/**
 * Entry point of `ConnectionManagerMixin`.
 */
@InternalSurfApi
object ConfigurationPhaseHook {

    /**
     * Runs the surf configuration phase for [player] of [manager] when the phase is installed, on
     * the virtual configuration thread Minestom started for the player. A failure propagates to
     * Minestom, which kicks the player.
     *
     * @return whether the phase ran, so that Minestom's own configuration phase must be skipped
     */
    @Blocking
    @JvmStatic
    fun configure(manager: ConnectionManagerDuck, player: Player, isFirstConfig: Boolean): Boolean {
        return ConfigurationPhase.run(manager, player, isFirstConfig)
    }
}
