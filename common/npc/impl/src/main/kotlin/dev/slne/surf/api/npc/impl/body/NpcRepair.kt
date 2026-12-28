package dev.slne.surf.api.npc.impl.body

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.npc.impl.NpcPlatform
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Checks every NPC of a server every second, also a deleted one whose body is not removed yet.
 *
 * It requests a flush where the body no longer matches the state: after a refused spawn, after
 * others removed or moved the body, after a retired body and after a missed event. The first NPC
 * starts it. An NPC whose check fails is logged and checked again in the next pass, and does not
 * keep the pass from the others.
 */
internal class NpcRepair(private val platform: NpcPlatform) {

    val flushes: Set<NpcFlush>
        field = ConcurrentHashMap.newKeySet<NpcFlush>()

    private val isStarted = AtomicBoolean()

    fun add(flush: NpcFlush) {
        flushes.add(flush)

        if (isStarted.compareAndSet(false, true)) {
            platform.scheduleRepeating(PERIOD_TICKS, ::checkAll)
        }
    }

    fun remove(flush: NpcFlush) {
        flushes.remove(flush)
    }

    private fun checkAll() {
        for (flush in flushes) {
            try {
                flush.check()
            } catch (e: Exception) {
                log.atSevere()
                    .withCause(e)
                    .log(
                        "Could not check the NPC %s of the plugin %s",
                        flush.npc.name,
                        flush.npc.owner,
                    )
            }
        }
    }

    private companion object {
        const val PERIOD_TICKS = 20
        val log = logger()
    }
}
