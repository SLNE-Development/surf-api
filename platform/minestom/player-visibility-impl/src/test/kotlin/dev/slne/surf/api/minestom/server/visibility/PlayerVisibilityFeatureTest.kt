package dev.slne.surf.api.minestom.server.visibility

import dev.slne.surf.api.minestom.player.SurfMinestomPlayer
import dev.slne.surf.api.minestom.server.surfMinestomServer
import dev.slne.surf.api.minestom.visibility.PlayerVisibility
import dev.slne.surf.api.spring.SurfContexts
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.Entity
import net.minestom.server.entity.Player
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.getBean

@EnvTest
class PlayerVisibilityFeatureTest {

    private fun withFeature(block: () -> Unit) {
        val api = surfMinestomServer {
            withPlayerVisibility {
                maxVisible = 1
                activateAt = 2
                deactivateBelow = 1
                refreshIntervalTicks = 1
            }
        }

        try {
            block()
        } finally {
            api.shutdown()
        }
    }

    private fun visibility(): PlayerVisibility = SurfContexts.root.getBean<PlayerVisibility>()

    private fun Env.tickTimes(count: Int) {
        repeat(count) { tick() }
    }

    @Test
    fun `the player visibility is an injectable root bean`(env: Env) = withFeature {
        assertInstanceOf(ManagedPlayerVisibility::class.java, visibility())
        assertSame(visibility(), PlayerVisibility.instance)
    }

    @Test
    fun `a player is managed once it joined`(env: Env) = withFeature {
        val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)

        assertTrue(visibility().isManaged(player))
        assertFalse(visibility().isLimited(player))
    }

    @Test
    fun `a server without the feature leaves every player unmanaged`(env: Env) {
        val api = surfMinestomServer()

        try {
            val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)

            assertInstanceOf(ManagedPlayerVisibility::class.java, visibility())
            assertFalse(visibility().isManaged(player))
            assertFalse(visibility().isLimited(player))
        } finally {
            api.shutdown()
        }
    }

    @Test
    fun `the limit shows a player only the nearest players`(env: Env) = withFeature {
        val instance = env.createFlatInstance()
        val viewer = env.createPlayer(instance, Pos.ZERO)
        val near = env.createPlayer(instance, Pos(1.0, 0.0, 0.0))
        val far = env.createPlayer(instance, Pos(5.0, 0.0, 0.0))

        env.tickTimes(5)

        assertTrue(visibility().isLimited(viewer))
        assertTrue(viewer in near.viewers, "the nearest player was hidden")
        assertFalse(viewer in far.viewers, "a player beyond the limit was shown")
    }

    @Test
    fun `a viewer rule restricts what a player sees on top of the limit`(env: Env) = withFeature {
        val instance = env.createFlatInstance()
        val viewer = env.createPlayer(instance, Pos.ZERO)
        val other = env.createPlayer(instance, Pos(1.0, 0.0, 0.0))

        env.tickTimes(5)
        assertTrue(viewer in other.viewers)

        visibility().updateViewerRule(viewer) { entity -> entity !== other }
        env.tickTimes(5)
        assertFalse(viewer in other.viewers, "the rule did not hide the player")

        visibility().updateViewerRule(viewer, null)
        env.tickTimes(5)
        assertTrue(viewer in other.viewers, "lifting the rule did not show the player again")
    }

    @Test
    fun `a player that left is no longer managed`(env: Env) = withFeature {
        val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)

        player.remove()
        env.tickTimes(2)

        assertFalse(visibility().isManaged(player))
    }

    @Test
    fun `a player that stays online gets its own viewable rule back once the feature is gone`(
        env: Env,
    ) {
        val api = surfMinestomServer { withPlayerVisibility() }
        val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)

        try {
            assertInstanceOf(SurfMinestomPlayer::class.java, player)
            assertTrue(hasViewableRule(player), "the feature did not take over the viewable rule")
        } finally {
            api.shutdown()
        }

        assertFalse(hasViewableRule(player), "the viewable rule outlived the feature")
    }

    private fun hasViewableRule(player: Player): Boolean {
        val viewEngine = Entity::class.java.getDeclaredField("viewEngine")
            .apply { isAccessible = true }
            .get(player)
        val viewableOption = viewEngine.javaClass.getDeclaredField("viewableOption")
            .apply { isAccessible = true }
            .get(viewEngine)
        val predicate = viewableOption.javaClass.getDeclaredField("predicate")
            .apply { isAccessible = true }
            .get(viewableOption)

        return predicate != null
    }
}
