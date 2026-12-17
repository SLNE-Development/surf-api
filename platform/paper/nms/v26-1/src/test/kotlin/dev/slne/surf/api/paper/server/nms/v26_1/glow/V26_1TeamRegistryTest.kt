package dev.slne.surf.api.paper.server.nms.v26_1.glow

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import net.minecraft.ChatFormatting
import java.util.*
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import kotlin.test.*

@OptIn(NmsUseWithCaution::class)
@Suppress("ClassName")
class V26_1TeamRegistryTest {

    private val registry = V26_1TeamRegistry()

    @Test
    fun `a color has no team before it is requested`() {
        assertNull(registry.getByColorOrNull(ChatFormatting.RED))
    }

    @Test
    fun `a color keeps its team`() {
        val team = registry.getByColor(ChatFormatting.RED)

        assertSame(team, registry.getByColor(ChatFormatting.RED))
        assertSame(team, registry.getByColorOrNull(ChatFormatting.RED))
    }

    @Test
    fun `every color gets a team of its own`() {
        val red = registry.getByColor(ChatFormatting.RED)
        val blue = registry.getByColor(ChatFormatting.BLUE)

        assertNotSame(red, blue)
        assertNotEquals(red.teamId, blue.teamId)
    }

    @Test
    fun `removeFromAll forgets the viewer for every team`() {
        val viewer = UUID.randomUUID()
        val red = registry.getByColor(ChatFormatting.RED)
        val blue = registry.getByColor(ChatFormatting.BLUE)
        red.markSeen(viewer)
        blue.markSeen(viewer)

        registry.removeFromAll(viewer)

        assertFalse(red.isSeen(viewer))
        assertFalse(blue.isSeen(viewer))
    }

    @Test
    fun `registries share no teams`() {
        val other = V26_1TeamRegistry()
        val viewer = UUID.randomUUID()
        val team = registry.getByColor(ChatFormatting.RED)
        team.markSeen(viewer)

        assertNull(other.getByColorOrNull(ChatFormatting.RED))
        other.removeFromAll(viewer)

        assertTrue(team.isSeen(viewer))
    }

    @Test
    fun `registries number their teams independently`() {
        val other = V26_1TeamRegistry()

        val first = registry.getByColor(ChatFormatting.RED)
        val second = other.getByColor(ChatFormatting.RED)

        assertEquals(first.teamId, second.teamId)
    }

    @Test
    fun `concurrent requests for one color return one team`() {
        val executor = Executors.newFixedThreadPool(CONCURRENT_THREADS)

        try {
            repeat(CONCURRENT_REPETITIONS) {
                val racingRegistry = V26_1TeamRegistry()
                val startBarrier = CyclicBarrier(CONCURRENT_THREADS)
                val tasks = List(CONCURRENT_THREADS) {
                    Callable {
                        startBarrier.await()
                        racingRegistry.getByColor(ChatFormatting.GREEN)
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
