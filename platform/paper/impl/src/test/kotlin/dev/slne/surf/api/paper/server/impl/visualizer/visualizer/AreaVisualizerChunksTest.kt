@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import dev.slne.surf.api.paper.server.coroutine.surfDispatchers
import dev.slne.surf.api.paper.server.coroutine.surfScope
import dev.slne.surf.api.paper.server.time.restoreStatics
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.papermc.paper.math.FinePosition
import io.papermc.paper.math.Position
import kotlinx.coroutines.*
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.ChunkSnapshot
import org.bukkit.World
import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration

/**
 * The chunk handling of an area visualizer that takes the height of its points from the highest
 * block, on stand-ins for the threads of a regionised server.
 */
class AreaVisualizerChunksTest {

    private val mainExecutor = Executors.newSingleThreadExecutor { Thread(it, MAIN_THREAD) }
    private val viewerExecutor = Executors.newSingleThreadExecutor { Thread(it, VIEWER_THREAD) }
    private val ownWorld: World = world(OWN_HEIGHT)
    private val otherWorld: World = world(OTHER_HEIGHT)
    private val viewerUuid = UUID.randomUUID()
    private val viewerReads = ConcurrentLinkedQueue<String>()
    private val addedHeights = ConcurrentLinkedQueue<Double>()
    private val recomputes = AtomicInteger()

    @AfterEach
    fun restore() {
        restoreStatics()
        unmockkStatic(Bukkit::class)
        mainExecutor.shutdownNow()
        viewerExecutor.shutdownNow()
    }

    @Test
    fun `the scan of the sent chunks runs on the thread of the viewer`() {
        val area = viewedAreaOn(viewerExecutor.asCoroutineDispatcher())

        area.startVisualizing()
        awaitPoints(LINE_BLOCKS)

        assertTrue(viewerReads.isNotEmpty(), "The scan never read the viewer")
        assertEquals(setOf(VIEWER_THREAD), viewerReads.toSet(), "Threads that read the viewer")
        assertEquals(setOf(OWN_HEIGHT + 1.0), addedHeights.toSet())
        area.close()
    }

    @Test
    fun `a viewer that leaves does not end the worker`() {
        val area = viewedAreaOn(RetiredEntityDispatcher())
        area.startVisualizing()
        awaitRecomputes(1)

        area.setCornerLocations(corners(LINE_BLOCKS + 10.0))

        awaitRecomputes(2)
        area.close()
    }

    @Test
    fun `a chunk of another world leaves the pending points alone`() {
        val area = unviewedAreaOn()
        area.startVisualizing()
        awaitRecomputes(1)

        val otherWorldChunk = chunk(otherWorld, chunkX = 0, height = OTHER_HEIGHT)

        area.onChunkBecameVisible(otherWorldChunk)
        area.onChunkBecameVisible(chunk(ownWorld, chunkX = 0))
        awaitPoints(CHUNK_BLOCKS)

        assertEquals(setOf(OWN_HEIGHT + 1.0), addedHeights.toSet())
        area.close()
    }

    private fun viewedAreaOn(viewerDispatcher: CoroutineDispatcher): SurfVisualizerAreaImpl {
        mockkStatic(Bukkit::class)
        every { Bukkit.getPlayer(viewerUuid) } returns viewer()

        return areaOn(viewerDispatcher, hasViewers = true)
    }

    private fun unviewedAreaOn(): SurfVisualizerAreaImpl {
        return areaOn(viewerExecutor.asCoroutineDispatcher(), hasViewers = false)
    }

    private fun areaOn(
        viewerDispatcher: CoroutineDispatcher,
        hasViewers: Boolean,
    ): SurfVisualizerAreaImpl {
        val mainDispatcher = mainExecutor.asCoroutineDispatcher()

        mockkStatic(SURF_COROUTINES_FILE)
        every { surfScope } returns CoroutineScope(SupervisorJob() + mainDispatcher)
        every { surfDispatchers } returns mockk {
            every { main } returns mainDispatcher
            every { entity(any()) } returns viewerDispatcher
        }

        return SurfVisualizerAreaImpl(
            useHighestYBlock = true,
            initialSettings = mockk(relaxed = true),
            initialCorners = corners(LINE_BLOCKS.toDouble()),
            placeDelay = Duration.ZERO,
            delegate = delegate(hasViewers),
        )
    }

    private fun delegate(hasViewers: Boolean): SurfVisualizerMultipleLocationsImpl {
        return mockk(relaxed = true) {
            every { isClosed() } returns false
            every { isVisualizing() } returns true
            every { hasViewers() } returns hasViewers
            every { viewerUuids } returns if (hasViewers) setOf(viewerUuid) else emptySet()
            every { world } returns ownWorld
            every { getWorldIfPresent() } returns ownWorld
            every { checkNotNullWorld() } returns true
            every { clearVisualLocations() } answers { recomputes.incrementAndGet() }
            every {
                addVisualLocations(any<Collection<Pair<FinePosition, BlockDisplaySettings>>>())
            } answers {
                val points = firstArg<Collection<Pair<FinePosition, BlockDisplaySettings>>>()

                addedHeights += points.map { point -> point.first.y() }
            }
        }
    }

    private fun viewer(): Player {
        return mockk(relaxed = true) {
            every { uniqueId } returns viewerUuid
            every { world } answers {
                viewerReads += currentThreadName()
                ownWorld
            }
            every { isChunkSent(any<Long>()) } answers {
                viewerReads += currentThreadName()
                true
            }
        }
    }

    private fun world(height: Int): World {
        val world = mockk<World>(relaxed = true)

        every { world.getChunkAtAsync(any<Int>(), any<Int>()) } answers {
            CompletableFuture.completedFuture(chunk(world, chunkX = firstArg(), height = height))
        }

        return world
    }

    private fun chunk(world: World, chunkX: Int, height: Int = OWN_HEIGHT): Chunk {
        val snapshot = mockk<ChunkSnapshot> {
            every { getHighestBlockYAt(any<Int>(), any<Int>()) } returns height
        }

        return mockk(relaxed = true) {
            every { this@mockk.world } returns world
            every { x } returns chunkX
            every { z } returns 0
            every { chunkKey } returns Chunk.getChunkKey(chunkX, 0)
            every { getChunkSnapshot(true, false, false, false) } returns snapshot
        }
    }

    private fun currentThreadName(): String {
        return Thread.currentThread().name.substringBefore(" @")
    }

    private fun corners(lineEnd: Double): List<FinePosition> {
        return listOf(Position.fine(0.0, 0.0, 0.0), Position.fine(lineEnd - 1.0, 0.0, 0.0))
    }

    private fun awaitPoints(count: Int) {
        awaitUntil("$count points were added") { addedHeights.size >= count }
    }

    private fun awaitRecomputes(count: Int) {
        awaitUntil("$count outlines were computed") { recomputes.get() >= count }
    }

    private fun awaitUntil(description: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + AWAIT_NANOS

        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out until $description" }
            Thread.sleep(POLL_MILLIS)
        }
    }

    /**
     * Rejects what it is given the way a dispatcher of Paper does for a removed entity: it cancels
     * the coroutine and lets it finish on another thread.
     */
    private class RetiredEntityDispatcher : CoroutineDispatcher() {

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            context.cancel(CancellationException("The entity was removed"))
            Dispatchers.IO.dispatch(context, block)
        }
    }

    private companion object {
        const val SURF_COROUTINES_FILE = "dev.slne.surf.api.paper.server.coroutine.SurfCoroutinesKt"
        const val MAIN_THREAD = "area-main"
        const val VIEWER_THREAD = "area-viewer"
        const val OWN_HEIGHT = 63
        const val OTHER_HEIGHT = 127
        const val LINE_BLOCKS = 41
        const val CHUNK_BLOCKS = 16
        const val AWAIT_NANOS = 10_000_000_000L
        const val POLL_MILLIS = 20L
    }
}
