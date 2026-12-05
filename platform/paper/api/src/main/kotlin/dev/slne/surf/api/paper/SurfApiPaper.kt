package dev.slne.surf.api.paper

import dev.slne.surf.api.core.SurfApiCore
import dev.slne.surf.api.paper.time.SkipOperations
import dev.slne.surf.api.paper.time.TimeSkipResult
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfApiBean
import dev.slne.surf.api.spring.surfBean
import org.bukkit.World
import org.bukkit.entity.Player
import org.jetbrains.annotations.ApiStatus
import kotlin.time.Duration

/**
 * Represents the API for SurfBukkit.
 */
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfApiPaper : SurfApiCore {
    val isFolia: Boolean
    val isCanvasMc: Boolean

    /**
     * Sends a player to a specified server.
     *
     * @param player The player to send.
     * @param server The name of the server to send the player to.
     */
    fun sendPlayerToServer(player: Player, server: String) {
        sendPlayerToServer(player.uniqueId, server)
    }

    /**
     * Advances the time of [world] by [timeToAdd] world ticks in equal steps, about one step per
     * server tick, and suspends until the last step.
     *
     * The skip takes about [duration]: the steps are 50 ms of wall-clock time apart, not exact
     * server ticks, and each step adds at least one world tick, so a skip of fewer world ticks than
     * steps ends earlier. Each step writes an absolute time through [World.setFullTime]; on server
     * builds with world clocks, a `ClockTimeSkipEvent` listener can cancel or change a step, and
     * the skip still ends after its last step. One skip runs per world at a time, and the world is
     * released when the skip ends, fails or is cancelled.
     *
     * Callable from any coroutine context; the time is written on surf-api's main dispatcher, the
     * global region on Folia.
     *
     * @param timeToAdd the world time to add, in ticks
     * @param duration how long the skip takes, rounded up to whole 50 ms steps; `null` adds at most
     * 100 world ticks per step
     * @return [TimeSkipResult.ALREADY_SKIPPING] without changing the time while another skip of
     * [world] runs
     * @throws IllegalArgumentException if [timeToAdd] is negative or moves the world time past
     * [Long.MAX_VALUE], if [duration] is negative or infinite, or, on server builds with world
     * clocks, if [world] has none; the world time is unchanged then
     */
    suspend fun skipTimeSmoothly(
        world: World,
        timeToAdd: Long,
        duration: Duration? = null,
    ): TimeSkipResult

    /**
     * Advances the time of [world] by the time [skipOperation] computes for it, like the overload
     * that takes the time to add.
     *
     * [skipOperation] runs once the world is marked as skipping, on the dispatcher that writes the
     * time, so it reads the time the skip starts from. Callable from any coroutine context; the time
     * is written on surf-api's main dispatcher, the global region on Folia.
     *
     * @param duration how long the skip takes, rounded up to whole 50 ms steps; `null` adds at most
     * 100 world ticks per step
     * @return [TimeSkipResult.ALREADY_SKIPPING] without changing the time while another skip of
     * [world] runs
     * @throws IllegalArgumentException if [duration] is negative or infinite, if [skipOperation]
     * returns a negative time or one that moves the world time past [Long.MAX_VALUE], or, on server
     * builds with world clocks, if [world] has none; the world time is unchanged then
     * @see SkipOperations
     */
    suspend fun skipTimeSmoothly(
        world: World,
        skipOperation: SkipOperations.SkipOperation,
        duration: Duration? = null,
    ): TimeSkipResult

    companion object {
        @InternalSurfApi
        val instance by surfBean<SurfApiPaper>()
    }
}
