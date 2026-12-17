package dev.slne.surf.api.paper.server.nms.v26_3.glow

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import net.minecraft.world.scores.TeamColor
import java.util.*
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import kotlin.test.*

@OptIn(NmsUseWithCaution::class)
@Suppress("ClassName")
class V26_3TeamRegistryTest {

    private val registry = V26_3TeamRegistry()

    @Test
    fun `a color has no team before it is requested`() {
        assertNull(registry.getByColorOrNull(TeamColor.RED))
    }

    @Test
    fun `a color keeps its team`() {
        val team = registry.getByColor(TeamColor.RED)

        assertSame(team, registry.getByColor(TeamColor.RED))
        assertSame(team, registry.getByColorOrNull(TeamColor.RED))
    }

    @Test
    fun `every color gets a team of its own`() {
        val red = registry.getByColor(TeamColor.RED)
        val blue = registry.getByColor(TeamColor.BLUE)

        assertNotSame(red, blue)
        assertNotEquals(red.teamId, blue.teamId)
    }

    @Test
    fun `team names stay unique when colors are requested in reverse order`() {
        val teamIds = TeamColor.entries
            .reversed()
            .map { color -> registry.getByColor(color).teamId }

        assertEquals(teamIds.size, teamIds.toSet().size)
    }

    @Test
    fun `removeFromAll forgets the viewer for every team`() {
        val viewer = UUID.randomUUID()
        val red = registry.getByColor(TeamColor.RED)
        val blue = registry.getByColor(TeamColor.BLUE)
        red.markSeen(viewer)
        blue.markSeen(viewer)

        registry.removeFromAll(viewer)

        assertFalse(red.isSeen(viewer))
        assertFalse(blue.isSeen(viewer))
    }

    @Test
    fun `registries share no teams`() {
        val other = V26_3TeamRegistry()
        val viewer = UUID.randomUUID()
        val team = registry.getByColor(TeamColor.RED)
        team.markSeen(viewer)

        assertNull(other.getByColorOrNull(TeamColor.RED))
        other.removeFromAll(viewer)

        assertTrue(team.isSeen(viewer))
    }

    @Test
    fun `registries number their teams independently`() {
        val other = V26_3TeamRegistry()

        val first = registry.getByColor(TeamColor.RED)
        val second = other.getByColor(TeamColor.RED)

        assertEquals(first.teamId, second.teamId)
    }

    @Test
    fun `concurrent requests for one color return one team`() {
        val executor = Executors.newFixedThreadPool(CONCURRENT_THREADS)

        try {
            repeat(CONCURRENT_REPETITIONS) {
                val racingRegistry = V26_3TeamRegistry()
                val startBarrier = CyclicBarrier(CONCURRENT_THREADS)
                val tasks = List(CONCURRENT_THREADS) {
                    Callable {
                        startBarrier.await()
                        racingRegistry.getByColor(TeamColor.GREEN)
                    }
                }
                val teams = executor.invokeAll(tasks).map { future -> future.get() }

                assertEquals(1, teams.distinct().size)
            }
        } finally {
            executor.shutdown()
        }
    }

    private companion object {
        const val CONCURRENT_THREADS = 8
        const val CONCURRENT_REPETITIONS = 200
    }
}
