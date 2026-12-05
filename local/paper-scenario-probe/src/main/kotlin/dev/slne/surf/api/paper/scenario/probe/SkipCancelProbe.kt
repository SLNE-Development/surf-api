package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.SurfApiPaper
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.coroutine.ticks
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.*
import org.bukkit.Server

/**
 * `skip-cancel <world>`: starts a smooth skip of 2000 ticks over 40, waits until the world's time
 * moved by more than the daylight cycle moves it in that time, cancels the skip's coroutine, and
 * then asks for a second, short skip.
 *
 * Replies `second=<result of the second skip>`. A skip that was cancelled has stopped, so the
 * second skip must succeed.
 */
@SpringComponent
class SkipCancelProbe(
    private val server: Server,
    private val api: SurfApiPaper,
    private val dispatchers: PaperDispatchers,
    private val scope: CoroutineScope,
) : ProbeAction {

    override val name = "skip-cancel"

    override suspend fun run(arguments: List<String>): String {
        val world = server.getWorld(arguments.single())
            ?: throw IllegalArgumentException("no world ${arguments.single()}")
        val start = withContext(dispatchers.main) { world.fullTime }
        val skip = scope.launch { api.skipTimeSmoothly(world, SKIP_TICKS, SKIP_DURATION) }

        withTimeout(RUNNING_TIMEOUT_MILLIS) {
            while (withContext(dispatchers.main) { world.fullTime } - start < ADVANCED_TICKS) {
                delay(POLL_MILLIS)
            }
        }

        skip.cancelAndJoin()

        val second = api.skipTimeSmoothly(world, SECOND_SKIP_TICKS, SECOND_SKIP_DURATION)

        return "second=$second"
    }

    private companion object {
        const val SKIP_TICKS = 2000L
        val SKIP_DURATION = 40.ticks
        const val ADVANCED_TICKS = 100L
        const val SECOND_SKIP_TICKS = 100L
        val SECOND_SKIP_DURATION = 1.ticks
        const val RUNNING_TIMEOUT_MILLIS = 5_000L
        const val POLL_MILLIS = 25L
    }
}
