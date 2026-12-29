package dev.slne.surf.api.paper.server.impl.npc

import dev.slne.surf.api.npc.NpcLocation
import dev.slne.surf.api.npc.ViewerNpc
import dev.slne.surf.api.npc.impl.ManagedNpc
import dev.slne.surf.api.npc.impl.NpcBody
import dev.slne.surf.api.npc.impl.NpcPlatform
import dev.slne.surf.api.npc.impl.NpcState
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsViewerRotationBridge
import dev.slne.surf.api.paper.npc.toLocation
import dev.slne.surf.api.spring.SurfLifecycle
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.Server
import org.bukkit.entity.Entity
import org.bukkit.entity.Mannequin
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import org.springframework.stereotype.Component
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * NPCs on Paper, whose bodies are mannequins with a text display as passenger.
 *
 * Every task runs on the schedulers of surf-api's [plugin], because the plugin that owns an NPC can
 * schedule nothing before it is enabled or after its enable failed. Nothing is scheduled while the
 * server stops or before surf-api is enabled.
 */
@OptIn(NmsUseWithCaution::class)
@Component
internal class PaperNpcPlatform(
    private val server: Server,
    private val plugin: Plugin,
    val rotationBridge: SurfPaperNmsViewerRotationBridge,
) : NpcPlatform, SurfLifecycle {

    /**
     * The NPC of every entity of a body, by the UUID of the entity. An entity has its entry before
     * it enters the world, because events about it fire while it enters.
     */
    val bodyEntities = ConcurrentHashMap<UUID, ManagedNpc>()

    /**
     * The rotation of every mannequin that is in the world or entering it, by its UUID.
     */
    val rotations = ConcurrentHashMap<UUID, PaperNpcRotation>()

    private val repetitionLock = Any()
    private var deferredRepetition: (() -> Unit)? = null

    private val canSchedule: Boolean
        get() = plugin.isEnabled && !server.isStopping

    override fun requireAvailable() = Unit

    override fun copyItem(item: Any): Any = (item as ItemStack).clone()

    override fun isChunkLoaded(location: NpcLocation): Boolean {
        val position = location.toLocation() ?: return false

        return position.world.isChunkLoaded(position.blockX shr 4, position.blockZ shr 4)
    }

    override fun execute(location: NpcLocation, task: () -> Unit): Boolean {
        if (!canSchedule) return false
        val position = location.toLocation() ?: return false

        server.regionScheduler.execute(plugin, position, task)

        return true
    }

    /**
     * Runs [task] on the thread that owns [entity], or [retired] once the entity is removed first.
     *
     * @return `false` if neither will run
     */
    fun execute(entity: Entity, task: () -> Unit, retired: () -> Unit): Boolean {
        if (!canSchedule) return false

        return entity.scheduler.run(plugin, { task() }, retired) != null
    }

    /**
     * Runs [task] on the thread that owns [entity] every [periodTicks] ticks, from the next tick
     * on, until it is cancelled or the entity is removed.
     *
     * @return `null` if it will never run
     */
    fun repeat(entity: Entity, periodTicks: Long, task: () -> Unit): ScheduledTask? {
        if (!canSchedule) return null

        return entity.scheduler.runAtFixedRate(plugin, { task() }, null, 1, periodTicks)
    }

    /**
     * Runs [task] on the thread that owns [entity] after [delayTicks] ticks, unless the entity is
     * removed first.
     */
    fun delay(entity: Entity, delayTicks: Long, task: () -> Unit) {
        if (canSchedule) {
            entity.scheduler.runDelayed(plugin, { task() }, null, delayTicks)
        }
    }

    fun isOwnedByCurrentThread(entity: Entity): Boolean = server.isOwnedByCurrentRegion(entity)

    override fun spawn(npc: ManagedNpc, state: NpcState): NpcBody? {
        val position = state.location.toLocation() ?: return null
        val mannequin = position.world.createEntity(position, Mannequin::class.java)
        val viewers = if (npc is ViewerNpc) PaperNpcViewers(server, plugin) else null
        val rotation = PaperNpcRotation(this, mannequin)
        val body = PaperNpcBody(this, npc, mannequin, state.location, viewers, rotation)

        return if (body.spawn(state)) body else null
    }

    /**
     * Forgets [entity] and removes it, on the thread that owns it. A dead entity, which a removed
     * one is, stays as it is: removing it again would fire its remove event a second time.
     */
    fun discard(entity: Entity) {
        bodyEntities.remove(entity.uniqueId)

        if (!server.isOwnedByCurrentRegion(entity)) {
            execute(entity, task = entity::remove, retired = {})
        } else if (!entity.isDead) {
            entity.remove()
        }
    }

    override fun scheduleRepeating(periodTicks: Int, task: () -> Unit) {
        val period = periodTicks.toLong()
        val start: () -> Unit = {
            server.globalRegionScheduler.runAtFixedRate(plugin, { task() }, period, period)
        }

        synchronized(repetitionLock) {
            if (canSchedule) {
                start()
            } else {
                deferredRepetition = start
            }
        }
    }

    override suspend fun onEnable() {
        synchronized(repetitionLock) {
            deferredRepetition?.invoke()
            deferredRepetition = null
        }
    }
}
