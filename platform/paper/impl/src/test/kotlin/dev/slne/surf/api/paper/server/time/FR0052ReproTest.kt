package dev.slne.surf.api.paper.server.time

import dev.slne.surf.api.paper.time.TimeSkipResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * FR-0052: `skipTimeSmoothly(world, timeToAdd)` passed `timeToAdd / 100` as the duration, which
 * is zero below 100 ticks, so `TimeHandler` divided by zero instead of returning a
 * `TimeSkipResult`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FR0052ReproTest {

    @AfterEach
    fun restore() {
        restoreStatics()
    }

    @Test
    fun `a skip of 50 ticks succeeds and advances the world by 50`() = runTest {
        routeSurfMainTo(StandardTestDispatcher(testScheduler))
        val world = StillWorld(time = 1_000)

        val result = surfApiPaper().skipTimeSmoothly(world.world, 50)

        assertEquals(TimeSkipResult.SUCCESS, result)
        assertEquals(1_050L, world.time)
    }
}
