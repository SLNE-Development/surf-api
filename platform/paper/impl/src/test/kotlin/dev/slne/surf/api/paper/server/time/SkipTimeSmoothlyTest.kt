package dev.slne.surf.api.paper.server.time

import dev.slne.surf.api.paper.coroutine.ticks
import dev.slne.surf.api.paper.time.TimeSkipResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class SkipTimeSmoothlyTest {

    @AfterEach
    fun restore() {
        restoreStatics()
    }

    @Test
    fun `a duration that does not divide the time spreads it over one step per tick`() = runTest {
        routeSurfMain()
        val world = StillWorld()

        val result = surfApiPaper().skipTimeSmoothly(world.world, 1_000, 7.ticks)

        assertEquals(TimeSkipResult.SUCCESS, result)
        assertEquals(listOf(142L, 285L, 428L, 571L, 714L, 857L, 1_000L), world.writes)
        assertEquals(300L, testScheduler.currentTime)
    }

    @Test
    fun `a skip whose writes are vetoed still ends and releases the world`() = runTest {
        routeSurfMain()
        val world = StillWorld(time = 1_000, isVetoing = true)
        val api = surfApiPaper()

        val first = api.skipTimeSmoothly(world.world, 500, 5.ticks)
        val second = api.skipTimeSmoothly(world.world, 500, 5.ticks)

        assertEquals(TimeSkipResult.SUCCESS, first)
        assertEquals(TimeSkipResult.SUCCESS, second)
        assertEquals(1_000L, world.time)
        assertEquals(10, world.writes.size)
    }

    @Test
    fun `without a duration a step adds at most 100 ticks`() = runTest {
        routeSurfMain()
        val world = StillWorld()

        surfApiPaper().skipTimeSmoothly(world.world, 250)

        assertEquals(listOf(83L, 166L, 250L), world.writes)
    }

    @Test
    fun `a skip of 199 ticks without a duration takes two steps`() = runTest {
        routeSurfMain()
        val world = StillWorld()

        surfApiPaper().skipTimeSmoothly(world.world, 199)

        assertEquals(listOf(99L, 199L), world.writes)
    }

    @Test
    fun `a negative time to add is rejected and releases the world`() = runTest {
        routeSurfMain()
        val world = StillWorld()
        val api = surfApiPaper()

        assertFailsWith<IllegalArgumentException> { api.skipTimeSmoothly(world.world, -1) }

        assertEquals(TimeSkipResult.SUCCESS, api.skipTimeSmoothly(world.world, 10))
    }

    @Test
    fun `a negative duration is rejected`() = runTest {
        routeSurfMain()
        val world = StillWorld()

        assertFailsWith<IllegalArgumentException> {
            surfApiPaper().skipTimeSmoothly(world.world, 100, (-1).ticks)
        }
        assertEquals(emptyList(), world.writes)
    }

    @Test
    fun `an infinite duration is rejected`() = runTest {
        routeSurfMain()
        val world = StillWorld()

        assertFailsWith<IllegalArgumentException> {
            surfApiPaper().skipTimeSmoothly(world.world, 100, Duration.INFINITE)
        }
        assertEquals(emptyList(), world.writes)
    }

    @Test
    fun `a world without a clock fails every skip and stays unchanged`() = runTest {
        routeSurfMain()
        val world = StillWorld(time = 1_000, hasClock = false)
        val api = surfApiPaper()

        assertFailsWith<IllegalArgumentException> { api.skipTimeSmoothly(world.world, 100) }
        assertFailsWith<IllegalArgumentException> { api.skipTimeSmoothly(world.world, 100) }

        assertEquals(1_000L, world.time)
    }

    @Test
    fun `a skip past the largest world time is rejected`() = runTest {
        routeSurfMain()
        val world = StillWorld(time = Long.MAX_VALUE - 10)

        assertFailsWith<IllegalArgumentException> {
            surfApiPaper().skipTimeSmoothly(world.world, 11)
        }
        assertEquals(emptyList(), world.writes)
    }

    private fun TestScope.routeSurfMain() {
        routeSurfMainTo(StandardTestDispatcher(testScheduler))
    }
}
