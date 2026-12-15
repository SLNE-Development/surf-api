@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import dev.slne.surf.api.paper.server.coroutine.surfScope
import dev.slne.surf.api.paper.server.time.restoreStatics
import dev.slne.surf.api.paper.server.time.routeSurfMainTo
import io.mockk.every
import io.mockk.mockk
import io.papermc.paper.math.FinePosition
import io.papermc.paper.math.Position
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

/**
 * The recompute worker of an area visualizer across stops and starts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AreaVisualizerWorkerTest {

    private val drawnPoints = ArrayList<FinePosition>()
    private var recomputes = 0

    @AfterEach
    fun restore() {
        restoreStatics()
    }

    @Test
    fun `a stop during a placement delay is redrawn completely by the next start`() = runTest {
        val area = areaOn(relaxedDelegate())
        area.startVisualizing()
        runCurrent()
        advanceTimeBy(25.milliseconds)
        runCurrent()
        area.stopVisualizing()
        runCurrent()

        area.startVisualizing()
        advanceUntilIdle()

        assertEquals(2, recomputes, "The interrupted outline was not recomputed")
        assertEquals(LINE_BLOCKS, drawnPoints.size, "The outline after the restart is incomplete")
        area.close()
    }

    @Test
    fun `a stop without a change does not redraw the outline`() = runTest {
        val area = areaOn(relaxedDelegate())
        area.startVisualizing()
        advanceUntilIdle()
        area.stopVisualizing()
        advanceUntilIdle()

        area.startVisualizing()
        advanceUntilIdle()

        assertEquals(1, recomputes)
        area.close()
    }

    private fun TestScope.areaOn(
        delegate: SurfVisualizerMultipleLocationsImpl,
    ): SurfVisualizerAreaImpl {
        val dispatcher = StandardTestDispatcher(testScheduler)
        routeSurfMainTo(dispatcher)
        every { surfScope } returns CoroutineScope(SupervisorJob() + dispatcher)

        return SurfVisualizerAreaImpl(
            useHighestYBlock = false,
            initialSettings = mockk(relaxed = true),
            initialCorners = listOf(
                Position.fine(0.0, 0.0, 0.0),
                Position.fine(LINE_BLOCKS - 1.0, 0.0, 0.0),
            ),
            placeDelay = 10.milliseconds,
            delegate = delegate,
        )
    }

    private fun relaxedDelegate(): SurfVisualizerMultipleLocationsImpl {
        return mockk(relaxed = true) {
            every { isClosed() } returns false
            every { checkNotNullWorld() } returns true
            every { clearVisualLocations() } answers {
                recomputes++
                drawnPoints.clear()
            }
            every {
                addVisualLocation(any<FinePosition>(), any<BlockDisplaySettings>())
            } answers {
                drawnPoints += firstArg<FinePosition>()
            }
        }
    }

    private companion object {
        const val LINE_BLOCKS = 11
    }
}
