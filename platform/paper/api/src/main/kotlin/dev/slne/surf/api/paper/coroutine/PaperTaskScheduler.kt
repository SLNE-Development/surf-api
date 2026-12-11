package dev.slne.surf.api.paper.coroutine

import io.papermc.paper.ServerBuildInfo
import net.kyori.adventure.key.Key
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin

/**
 * The part of Paper's schedulers that [PluginDispatchers] uses, separated so that the dispatch
 * protocol can be tested without a server.
 *
 * The `run*` functions may throw when Paper refuses the task, for example with an
 * `IllegalPluginAccessException` once the plugin is disabled.
 */
internal interface PaperTaskScheduler {

    /**
     * Whether the server ticks regions on separate threads, as Folia does.
     */
    val isRegionized: Boolean

    /**
     * Whether the global region runs tasks now.
     *
     * `false` while the server starts, until the global region ticked once, and while the server
     * stops. Meaningful only when [isRegionized].
     */
    val isGlobalRegionTicking: Boolean

    /**
     * Lets the scheduler record the first tick of the global region. Called once the plugin may
     * schedule.
     */
    fun observeGlobalRegion() {}

    fun isGlobalTickThread(): Boolean

    fun isOwnedByCurrentRegion(world: World, chunkX: Int, chunkZ: Int): Boolean

    fun isOwnedByCurrentRegion(entity: Entity): Boolean

    /**
     * Whether [entity] is still in a world, or is a connected player.
     */
    fun isAlive(entity: Entity): Boolean

    fun runGlobal(task: Runnable)

    fun runRegion(world: World, chunkX: Int, chunkZ: Int, task: Runnable)

    /**
     * Schedules [task] on the thread that owns [entity], or [retired] once the entity is removed
     * first.
     *
     * @return `false` if the entity is already retired; then neither callback runs
     */
    fun runEntity(entity: Entity, task: Runnable, retired: Runnable): Boolean

    /**
     * Schedules [task] on the global region after [delayTicks] ticks.
     *
     * @param delayTicks at least 1
     */
    fun runGlobalDelayed(task: Runnable, delayTicks: Long): DelayedTask

    /**
     * Schedules [task] on the thread that owns the chunk after [delayTicks] ticks of its region.
     *
     * @param delayTicks at least 1
     */
    fun runRegionDelayed(
        world: World,
        chunkX: Int,
        chunkZ: Int,
        task: Runnable,
        delayTicks: Long,
    ): DelayedTask

    /**
     * Schedules [task] on the thread that owns [entity] after [delayTicks] ticks of its scheduler,
     * or runs [retired] once the entity is removed first.
     *
     * @param delayTicks at least 1
     * @return `null` if the entity is already retired; then neither callback runs
     */
    fun runEntityDelayed(
        entity: Entity,
        task: Runnable,
        retired: Runnable,
        delayTicks: Long,
    ): DelayedTask?
}

/**
 * A task scheduled to run after a number of ticks.
 */
internal fun interface DelayedTask {

    /**
     * Stops the task from running, if it did not run yet.
     */
    fun cancel()
}

/**
 * [PaperTaskScheduler] on Paper's region-aware schedulers, scheduling on behalf of [plugin].
 */
internal class BukkitPaperTaskScheduler(private val plugin: Plugin) : PaperTaskScheduler {

    override val isRegionized: Boolean = REGIONIZED

    override val isGlobalRegionTicking: Boolean
        get() = hasGlobalRegionTicked && !Bukkit.isStopping()

    /**
     * Schedules one global region task that records the first tick, until a tick was recorded.
     * A refused task is logged once per JVM at debug level.
     */
    override fun observeGlobalRegion() {
        if (!REGIONIZED || hasGlobalRegionTicked) return

        try {
            Bukkit.getGlobalRegionScheduler().execute(plugin) { hasGlobalRegionTicked = true }
        } catch (exception: RuntimeException) {
            if (hasLoggedRefusal) return

            hasLoggedRefusal = true
            plugin.slF4JLogger.debug(
                "The global region refused the task that records its first tick",
                exception,
            )
        }
    }

    override fun isGlobalTickThread(): Boolean = Bukkit.isGlobalTickThread()

    override fun isOwnedByCurrentRegion(world: World, chunkX: Int, chunkZ: Int): Boolean {
        return Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ)
    }

    override fun isOwnedByCurrentRegion(entity: Entity): Boolean {
        return Bukkit.isOwnedByCurrentRegion(entity)
    }

    override fun isAlive(entity: Entity): Boolean {
        return entity.isValid || (entity is Player && entity.isConnected)
    }

    override fun runGlobal(task: Runnable) {
        Bukkit.getGlobalRegionScheduler().run(plugin) { task.run() }
    }

    override fun runRegion(world: World, chunkX: Int, chunkZ: Int, task: Runnable) {
        Bukkit.getRegionScheduler().run(plugin, world, chunkX, chunkZ) { task.run() }
    }

    override fun runEntity(entity: Entity, task: Runnable, retired: Runnable): Boolean {
        return entity.scheduler.run(plugin, { task.run() }, retired) != null
    }

    override fun runGlobalDelayed(task: Runnable, delayTicks: Long): DelayedTask {
        val scheduled = Bukkit.getGlobalRegionScheduler().runDelayed(
            plugin,
            { task.run() },
            delayTicks,
        )

        return DelayedTask { scheduled.cancel() }
    }

    override fun runRegionDelayed(
        world: World,
        chunkX: Int,
        chunkZ: Int,
        task: Runnable,
        delayTicks: Long,
    ): DelayedTask {
        val scheduled = Bukkit.getRegionScheduler().runDelayed(
            plugin,
            world,
            chunkX,
            chunkZ,
            { task.run() },
            delayTicks,
        )

        return DelayedTask { scheduled.cancel() }
    }

    override fun runEntityDelayed(
        entity: Entity,
        task: Runnable,
        retired: Runnable,
        delayTicks: Long,
    ): DelayedTask? {
        val scheduled = entity.scheduler.runDelayed(
            plugin,
            { task.run() },
            retired,
            delayTicks,
        ) ?: return null

        return DelayedTask { scheduled.cancel() }
    }

    private companion object {
        private val FOLIA_BRAND_ID = Key.key("papermc", "folia")
        val REGIONIZED = ServerBuildInfo.buildInfo().isBrandCompatible(FOLIA_BRAND_ID)

        @Volatile
        var hasGlobalRegionTicked = false

        @Volatile
        var hasLoggedRefusal = false
    }
}
