package dev.slne.surf.api.paper.server.time

import dev.slne.surf.api.paper.time.TimeSkipResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * FR-0037: `skipTimeSmoothly` derived its duration as `timeToAdd / 100`, which is zero for fewer
 * than 100 ticks and divided by zero, and a cancelled skip left its world locked.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FR0037ReproTest {

    @AfterEach
    fun restore() {
        restoreStatics()
    }

    @Test
    fun `a skip of 50 ticks succeeds and ends 50 ticks later`() = runTest {
        routeSurfMainTo(StandardTestDispatcher(testScheduler))
        val world = StillWorld()

        val result = surfApiPaper().skipTimeSmoothly(world.world, 50)

        assertEquals(TimeSkipResult.SUCCESS, result)
        assertEquals(50L, world.time)
    }

    @Test
    fun `a cancelled skip does not lock its world`() = runTest {
        routeSurfMainTo(StandardTestDispatcher(testScheduler))
        val world = StillWorld()
        val skip = launch { TimeHandler.skipInSteps(world.world, 1_000, 10) }
        runCurrent()
        advanceTimeBy(120)
        skip.cancelAndJoin()

        val result = TimeHandler.skipInSteps(world.world, 100, 10)

        assertEquals(TimeSkipResult.SUCCESS, result)
    }
}
