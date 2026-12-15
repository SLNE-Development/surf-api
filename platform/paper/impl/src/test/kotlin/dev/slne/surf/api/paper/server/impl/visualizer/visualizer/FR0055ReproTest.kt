@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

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
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.time.Duration

/**
 * FR-0055: the area visualizer's worker consumes its recompute channel with `consumeEach`, which
 * cancels the channel when the worker ends. After `stopVisualizing()` or a second
 * `startVisualizing()`, corner changes no longer trigger a recompute.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FR0055ReproTest {

    private val oldCorners = square(0.0)
    private val newCorners = square(100.0)
    private var recomputes = 0

    @AfterEach
    fun restore() {
        restoreStatics()
    }

    @Test
    fun `corner changes still recompute after stop and start`() = runTest {
        val delegate = relaxedDelegate()
        val area = areaOn(delegate)
        area.startVisualizing()
        runCurrent()
        area.stopVisualizing()
        runCurrent()
        area.startVisualizing()
        runCurrent()
        val recomputesBefore = recomputes

        area.setCornerLocations(newCorners)
        runCurrent()

        assertEquals(
            recomputesBefore + 1,
            recomputes,
            "setCornerLocations after stop/start did not recompute the outline",
        )
        area.close()
    }

    @Test
    fun `corner changes still recompute after a second start`() = runTest {
        val delegate = relaxedDelegate()
        val area = areaOn(delegate)
        area.startVisualizing()
        runCurrent()
        area.startVisualizing()
        runCurrent()
        val recomputesBefore = recomputes

        area.setCornerLocations(newCorners)
        runCurrent()

        assertEquals(
            recomputesBefore + 1,
            recomputes,
            "setCornerLocations after a second start did not recompute the outline",
        )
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
            initialCorners = oldCorners,
            placeDelay = Duration.ZERO,
            delegate = delegate,
        )
    }

    private fun relaxedDelegate(): SurfVisualizerMultipleLocationsImpl {
        return mockk(relaxed = true) {
            every { isClosed() } returns false
            every { checkNotNullWorld() } returns true
            every { clearVisualLocations() } answers { recomputes++ }
        }
    }

    private fun square(offset: Double): List<FinePosition> {
        return listOf(
            Position.fine(offset, 0.0, offset),
            Position.fine(offset + 10, 0.0, offset),
            Position.fine(offset + 10, 0.0, offset + 10),
            Position.fine(offset, 0.0, offset + 10),
        )
    }
}
