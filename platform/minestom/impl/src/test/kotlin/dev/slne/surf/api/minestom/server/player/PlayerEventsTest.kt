package dev.slne.surf.api.minestom.server.player

import dev.slne.surf.api.minestom.extension.addListener
import dev.slne.surf.api.minestom.player.PlayerLimit
import dev.slne.surf.api.minestom.player.event.AsyncPlayerCountEvent
import dev.slne.surf.api.minestom.player.event.AsyncPlayerSpawnLocationEvent
import dev.slne.surf.api.minestom.player.event.PlayerJoinEvent
import dev.slne.surf.api.minestom.server.impl.player.PlayerEvents
import dev.slne.surf.api.minestom.server.surfMinestomServer
import dev.slne.surf.api.spring.SurfContexts
import net.minestom.server.coordinate.Pos
import net.minestom.server.event.EventDispatcher
import net.minestom.server.event.EventListener
import net.minestom.server.event.EventNode
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.getBean
import java.util.concurrent.CompletableFuture

@EnvTest
class PlayerEventsTest {

    @Test
    fun `a player beyond the limit is refused unless a listener lets them in`(env: Env) {
        val instance = env.createFlatInstance()
        val first = env.createPlayer(instance, Pos.ZERO)
        val second = env.createPlayer(instance, Pos.ZERO)
        val node = EventNode.all("player-count-test")
        env.process().eventHandler().addChild(node)
        val api = surfMinestomServer()
        PlayerLimit.instance.maxPlayers = 1

        try {
            val results = mutableListOf<AsyncPlayerCountEvent.Result>()
            node.addListener<AsyncPlayerCountEvent> { event ->
                results += event.result

                if (event.player === first) {
                    event.allow()
                }
            }

            assertTrue(onVirtualThread { PlayerEvents.admit(first) })
            assertFalse(onVirtualThread { PlayerEvents.admit(second) })
            assertEquals(
                listOf(
                    AsyncPlayerCountEvent.Result.KICK_FULL,
                    AsyncPlayerCountEvent.Result.KICK_FULL,
                ),
                results,
            )
        } finally {
            api.shutdown()
            env.process().eventHandler().removeChild(node)
        }
    }

    @Test
    fun `everyone is admitted without a limit`(env: Env) {
        val instance = env.createFlatInstance()
        val player = env.createPlayer(instance, Pos.ZERO)
        val api = surfMinestomServer()

        try {
            assertNull(PlayerLimit.instance.maxPlayers)
            assertFalse(PlayerLimit.instance.isFull)
            assertTrue(onVirtualThread { PlayerEvents.admit(player) })
        } finally {
            api.shutdown()
        }
    }

    @Test
    fun `a limit must be greater than zero`(env: Env) {
        val api = surfMinestomServer()

        try {
            assertThrows<IllegalArgumentException> { PlayerLimit.instance.maxPlayers = 0 }
            assertNull(PlayerLimit.instance.maxPlayers)
        } finally {
            api.shutdown()
        }
    }

    @Test
    fun `the limit is a bean of the root context that the server configures`(env: Env) {
        val api = surfMinestomServer { maxPlayers = 7 }

        try {
            val limit = SurfContexts.root.getBean<PlayerLimit>()

            assertSame(limit, PlayerLimit.instance)
            assertEquals(7, limit.maxPlayers)
        } finally {
            api.shutdown()
        }

        val restarted = surfMinestomServer()

        try {
            assertNull(PlayerLimit.instance.maxPlayers)
        } finally {
            restarted.shutdown()
        }
    }

    @Test
    fun `the spawn location event decides where the player spawns`(env: Env) {
        val instance = env.createFlatInstance()
        val other = env.createFlatInstance()
        val player = env.createPlayer(instance, Pos.ZERO)
        val node = EventNode.all("spawn-location-test")
        env.process().eventHandler().addChild(node)

        try {
            node.addListener<AsyncPlayerSpawnLocationEvent> { event ->
                assertSame(instance, event.instance)
                event.instance = other
                event.position = Pos(1.0, 2.0, 3.0)
            }

            val configuration = AsyncPlayerConfigurationEvent(player, true)
            configuration.spawningInstance = instance
            onVirtualThread { PlayerEvents.chooseSpawnLocation(configuration) }

            assertSame(other, configuration.spawningInstance)
            assertEquals(Pos(1.0, 2.0, 3.0), player.respawnPoint)
        } finally {
            env.process().eventHandler().removeChild(node)
        }
    }

    @Test
    fun `joining players are announced through the join event`(env: Env) {
        val joined = mutableListOf<String>()
        val node = EventNode.all("join-test")
        node.addListener<PlayerJoinEvent> { event ->
            joined += event.player.username
            event.joinMessage = null
        }
        env.process().eventHandler().addChild(node)

        val api = surfMinestomServer()

        try {
            val instance = env.createFlatInstance()
            val player = env.createPlayer(instance, Pos.ZERO)
            assertEquals(listOf(player.username), joined)
        } finally {
            api.shutdown()
            env.process().eventHandler().removeChild(node)
        }
    }

    @Test
    fun `the player count is checked before listeners registered later on the global handler`(env: Env) {
        val instance = env.createFlatInstance()
        val player = env.createPlayer(instance, Pos.ZERO)
        val calls = mutableListOf<String>()
        val node = EventNode.all("admission-order-test")
        val handler = env.process().eventHandler()
        handler.addChild(node)
        node.addListener<AsyncPlayerCountEvent> { calls += "count" }

        PlayerEvents.install(node, configurationPhase = false)
        val later = EventListener.of(AsyncPlayerConfigurationEvent::class.java) { calls += "later" }
        handler.addListener(later)

        try {
            onVirtualThread { EventDispatcher.call(AsyncPlayerConfigurationEvent(player, true)) }
            assertEquals(listOf("count", "later"), calls)
        } finally {
            handler.removeListener(later)
            PlayerEvents.uninstall()
            handler.removeChild(node)
        }

        calls.clear()
        onVirtualThread { EventDispatcher.call(AsyncPlayerConfigurationEvent(player, true)) }
        assertTrue(calls.isEmpty())
    }

    /**
     * Runs [block] on a virtual thread, as async events and the configuration phase do.
     */
    private fun <T> onVirtualThread(block: () -> T): T {
        val result = CompletableFuture<T>()
        Thread.startVirtualThread {
            runCatching(block).fold(result::complete, result::completeExceptionally)
        }

        return result.join()
    }
}
