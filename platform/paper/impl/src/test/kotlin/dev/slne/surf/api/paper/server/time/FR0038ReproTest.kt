package dev.slne.surf.api.paper.server.time

import dev.slne.surf.api.paper.time.SkipOperations
import dev.slne.surf.api.paper.time.TimeSkipResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * FR-0038: `skipTimeSmoothly` took a duration without a unit. A skip operation that was fewer than
 * 100 ticks away divided by zero, a duration above `timeToAdd` never finished on a world whose
 * clock does not advance, and a cancelled skip locked its world.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FR0038ReproTest {

    @AfterEach
    fun restore() {
        restoreStatics()
    }

    @Test
    fun `next day 50 ticks before dawn succeeds and ends at dawn`() = runTest {
        routeSurfMainTo(StandardTestDispatcher(testScheduler))
        val world = StillWorld(time = 450L)

        val result = surfApiPaper().skipTimeSmoothly(world.world, SkipOperations.NEXT_DAY)

        assertEquals(TimeSkipResult.SUCCESS, result)
        assertEquals(500L, world.time)
    }

    @Test
    fun `more steps than ticks finish on a world whose clock does not advance`() = runTest {
        routeSurfMainTo(StandardTestDispatcher(testScheduler))
        val world = StillWorld()

        val result = withTimeoutOrNull(10_000) {
            TimeHandler.skipInSteps(world.world, 100, 200)
        }

        assertEquals(TimeSkipResult.SUCCESS, result)
        assertEquals(100L, world.time)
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
