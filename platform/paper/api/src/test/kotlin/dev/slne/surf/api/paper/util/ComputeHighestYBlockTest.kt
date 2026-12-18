package dev.slne.surf.api.paper.util

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.plugin.SurfPaperPluginRuntime
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.*
import org.bukkit.Chunk
import org.bukkit.HeightMap
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.plugin.Plugin
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.spongepowered.math.vector.Vector3i
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Checks that [computeHighestYBlock] reads the heightmap on the thread that owns the chunk, as
 * Folia demands, and works for a caller on any thread. The mocked world fails every call off the
 * region thread and offers no chunk snapshot.
 */
class ComputeHighestYBlockTest {

    private val regionExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, REGION_THREAD)
    }
    private val plugin = mockk<Plugin>()
    private val world = mockk<World>()

    @BeforeEach
    fun mockWorld() {
        every { world.getChunkAtAsync(any<Int>(), any<Int>()) } answers {
            CompletableFuture.completedFuture(mockk<Chunk>())
        }
        every {
            world.getHighestBlockYAt(any<Int>(), any<Int>(), HeightMap.MOTION_BLOCKING)
        } answers {
            check(Thread.currentThread().name.startsWith(REGION_THREAD)) {
                "The heightmap was read off the region thread: ${Thread.currentThread().name}"
            }

            HEIGHTS.getValue(firstArg<Int>() to secondArg<Int>())
        }
    }

    @AfterEach
    fun uninstallRuntime() {
        SurfPaperPluginRuntime.uninstall()
        regionExecutor.shutdownNow()
    }

    @Test
    fun `an async caller gets the height of every point from the region thread`() {
        installDispatchers(regionExecutor.asCoroutineDispatcher())
        val points = listOf(
            Vector3i(5, 0, 7),
            Vector3i(20, 0, -3),
            Vector3i(6, 0, 8),
            Vector3i(-1, 0, -1),
        )

        val result = runBlocking(Dispatchers.Default) {
            points.computeHighestYBlock(plugin, world)
        }

        assertEquals(
            listOf(
                Vector3i(5, 70, 7),
                Vector3i(20, 12, -3),
                Vector3i(6, 71, 8),
                Vector3i(-1, 3, -1),
            ),
            result,
        )
    }

    @Test
    fun `no points need no chunk`() {
        installDispatchers(regionExecutor.asCoroutineDispatcher())

        val result = runBlocking { emptyList<Vector3i>().computeHighestYBlock(plugin, world) }

        assertEquals(emptyList(), result)
        verify(exactly = 0) { world.getChunkAtAsync(any<Int>(), any<Int>()) }
    }

    @Test
    fun `a disabled plugin cancels the computation`() {
        installDispatchers(RejectingDispatcher)

        assertFailsWith<CancellationException> {
            runBlocking(Dispatchers.Default) {
                listOf(Vector3i(5, 0, 7)).computeHighestYBlock(plugin, world)
            }
        }
    }

    private fun installDispatchers(region: CoroutineDispatcher) {
        val dispatchers = object : PaperDispatchers {
            override val main: CoroutineDispatcher get() = error("unused")
            override val async: CoroutineDispatcher get() = Dispatchers.Default

            override fun region(world: World, chunkX: Int, chunkZ: Int): CoroutineDispatcher {
                return region
            }

            override fun region(location: Location): CoroutineDispatcher = region

            override fun entity(entity: Entity): CoroutineDispatcher = error("unused")
        }
        val runtime = mockk<SurfPaperPluginRuntime> {
            every { dispatchers(plugin) } returns dispatchers
        }

        SurfPaperPluginRuntime.install(runtime)
    }

    /**
     * Rejects work like the dispatchers of a disabled plugin: cancels the coroutine and finishes
     * the block elsewhere.
     */
    private object RejectingDispatcher : CoroutineDispatcher() {

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            context.cancel(CancellationException("The plugin is disabled"))
            Dispatchers.IO.dispatch(Dispatchers.IO, block)
        }
    }

    private companion object {
        const val REGION_THREAD = "region-thread"

        val HEIGHTS = mapOf((5 to 7) to 70, (6 to 8) to 71, (20 to -3) to 12, (-1 to -1) to 3)
    }
}
