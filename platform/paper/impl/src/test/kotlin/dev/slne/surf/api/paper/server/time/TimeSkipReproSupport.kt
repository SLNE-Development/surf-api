package dev.slne.surf.api.paper.server.time

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.server.coroutine.surfDispatchers
import dev.slne.surf.api.paper.server.impl.SurfApiPaperImpl
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.papermc.paper.ServerBuildInfo
import kotlinx.coroutines.CoroutineDispatcher
import org.bukkit.World
import java.lang.reflect.Proxy
import java.util.*

private const val SURF_COROUTINES_FILE = "dev.slne.surf.api.paper.server.coroutine.SurfCoroutinesKt"

/**
 * A world whose clock a test controls. The clock only moves when a time skip sets it, like a world
 * with the daylight cycle turned off.
 *
 * The proxy implements only `World` methods that every supported 26.3 build has, so a skip that
 * calls a newer method fails here.
 *
 * @param hasClock `false` for a world without a world clock, like the nether; its writes throw
 * like those of a server build with world clocks
 * @param isVetoing `true` to ignore every write, like a cancelling `ClockTimeSkipEvent` listener
 */
internal class StillWorld(
    @Volatile var time: Long = 0L,
    private val hasClock: Boolean = true,
    private val isVetoing: Boolean = false,
) {
    val uid: UUID = UUID.randomUUID()

    /**
     * Every time a skip wrote, in order, including ignored writes.
     */
    val writes: MutableList<Long> = Collections.synchronizedList(ArrayList())

    val world: World = Proxy.newProxyInstance(
        World::class.java.classLoader,
        arrayOf(World::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getUID" -> uid
            "getFullTime" -> time
            "setFullTime" -> {
                write(args[0] as Long)
                null
            }

            else -> throw UnsupportedOperationException(method.name)
        }
    } as World

    private fun write(newTime: Long) {
        require(hasClock) { "Cannot set time in world without world clock" }

        writes += newTime

        if (!isVetoing) {
            time = newTime
        }
    }
}

/**
 * Routes `surfDispatchers.main`, the dispatcher [TimeHandler] skips on, to [dispatcher].
 */
internal fun routeSurfMainTo(dispatcher: CoroutineDispatcher) {
    mockkStatic(SURF_COROUTINES_FILE)
    val dispatchers = mockk<PaperDispatchers> { every { main } returns dispatcher }

    every { surfDispatchers } returns dispatchers
}

internal fun restoreStatics() {
    unmockkStatic(SURF_COROUTINES_FILE)
    unmockkStatic(ServerBuildInfo::class)
}

/**
 * The public `SurfApiPaper` implementation, built without a server.
 */
internal fun surfApiPaper(): SurfApiPaperImpl {
    mockkStatic(ServerBuildInfo::class)
    every { ServerBuildInfo.buildInfo() } returns mockk(relaxed = true)

    return SurfApiPaperImpl()
}
