package dev.slne.surf.api.npc.impl.body

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.npc.NpcAnimation
import dev.slne.surf.api.npc.NpcLocation
import dev.slne.surf.api.npc.impl.ManagedNpc
import dev.slne.surf.api.npc.impl.NpcBody
import dev.slne.surf.api.npc.impl.NpcState
import dev.slne.surf.api.npc.impl.NpcStateChange
import java.util.concurrent.atomic.AtomicReference

/**
 * Keeps the body of [npc] in line with its state.
 *
 * A flush reads the latest state, compares it with what the body shows and applies the difference.
 * Requests made before it starts share it, and requests made while it runs lead to one more.
 *
 * It runs on the thread that owns the body or, without one, on the thread that owns the location of
 * the NPC. The remains of a gone body are removed on the thread of the location it was spawned at,
 * or, if that one takes no task, such as in a world that is gone, on the thread of the location of
 * the NPC. A flush that removes a body spawns nothing: it requests another flush. A flush on the
 * thread of a location that the NPC has left, with no remains of a body to remove there, touches no
 * entity and requests another flush as well.
 *
 * At most one flush of an NPC is scheduled or running. [phase] enforces this, and with it hands the
 * body from the thread of one flush to that of the next. Only the thread that moved [phase] out of
 * [Phase.IDLE], and the flush it scheduled, write [shown] and [isRefusalLogged].
 */
internal class NpcFlush(val npc: ManagedNpc, private val bodies: NpcBodies) {

    private val phase = AtomicReference(Phase.IDLE)

    @Volatile
    private var shown: ShownBody? = null

    private var isRefusalLogged = false

    fun request() {
        val previous = phase.getAndUpdate { current: Phase ->
            when (current) {
                Phase.IDLE -> Phase.SCHEDULED
                Phase.RUNNING -> Phase.RUNNING_DIRTY
                Phase.SCHEDULED, Phase.RUNNING_DIRTY -> current
            }
        }

        if (previous == Phase.IDLE) {
            schedule()
        }
    }

    /**
     * Requests a flush if the body does not match the state and none is pending. Reads only what
     * any thread may read.
     */
    fun check() {
        if (isOutdated() && phase.compareAndSet(Phase.IDLE, Phase.SCHEDULED)) {
            schedule()
        }
    }

    fun play(animation: NpcAnimation) {
        val body = shown?.body ?: return

        body.execute(
            task = {
                if (shown?.body === body && !npc.isDeleted) {
                    body.play(animation)
                }
            },
            retired = {},
        )
    }

    /**
     * Hands a flush to a thread, or returns to [Phase.IDLE] so that a later request or the repair
     * tries again.
     *
     * A deleted NPC without an intact body, for which every thread refuses the flush, such as one
     * of a world that is gone, has nothing left to remove and is forgotten. If the scheduler or the
     * read of the body throws, the failure is logged and the NPC is kept.
     */
    private fun schedule() {
        try {
            if (submit()) return

            if (npc.isDeleted && shown?.body?.isIntact != true) {
                shown = null
                bodies.forget(this)
            }
        } catch (e: Exception) {
            log.atSevere()
                .withCause(e)
                .log(
                    "Could not schedule a flush of the NPC %s of the plugin %s",
                    npc.name,
                    npc.owner,
                )
        }

        phase.set(Phase.IDLE)
    }

    private fun submit(): Boolean {
        val current = shown ?: return submitAt(npc.location)
        val isOnBody = current.body.execute(task = { run(scheduledFor = null) }, retired = ::retire)

        return isOnBody ||
            submitAt(current.state.location) ||
            submitAt(npc.location, isBodyUnreachable = true)
    }

    private fun submitAt(location: NpcLocation, isBodyUnreachable: Boolean = false): Boolean {
        val chunk = location.chunk

        return bodies.platform.execute(location) {
            run(scheduledFor = chunk, isBodyUnreachable = isBodyUnreachable)
        }
    }

    /**
     * @param scheduledFor the chunk on whose thread the flush runs, or `null` if it runs on the
     *   thread of the body
     * @param isBodyUnreachable whether the body and the location it was spawned at both refused the
     *   flush
     */
    private fun run(scheduledFor: NpcChunk?, isBodyUnreachable: Boolean = false) {
        phase.set(Phase.RUNNING)

        try {
            flush(scheduledFor, isBodyUnreachable)
        } finally {
            if (!phase.compareAndSet(Phase.RUNNING, Phase.IDLE)) {
                phase.set(Phase.SCHEDULED)
                schedule()
            }
        }
    }

    private fun flush(scheduledFor: NpcChunk?, isBodyUnreachable: Boolean) {
        val state = npc.state
        val current = shown
        val threadState = if (current == null || isBodyUnreachable) state else current.state
        if (scheduledFor != null && scheduledFor != threadState.location.chunk) {
            request()
            return
        }

        if (current != null) {
            update(current, state)
        } else if (state.hasBody) {
            spawn(state)
        }

        if (state.isDeleted && shown == null) {
            bodies.forget(this)
        }
    }

    private fun update(current: ShownBody, state: NpcState) {
        val change = NpcStateChange(previous = current.state, state = state)

        if (state.hasBody && !change.isPositionChanged && current.body.isIntact) {
            current.body.apply(change)
            shown = ShownBody(current.body, state)
            return
        }

        current.body.remove()
        shown = null

        if (state.hasBody) {
            request()
        }
    }

    private fun spawn(state: NpcState) {
        if (!bodies.platform.isChunkLoaded(state.location)) return

        val body = bodies.platform.spawn(npc, state)

        if (body != null) {
            shown = ShownBody(body, state)
        } else if (!isRefusalLogged) {
            isRefusalLogged = true
            log.atWarning()
                .log("The server refused to spawn the NPC %s of the plugin %s", npc.name, npc.owner)
        }
    }

    /**
     * Leaves the flush to the repair, because a server may call this where it must neither remove
     * entities nor load chunks.
     */
    private fun retire() {
        phase.set(Phase.IDLE)
    }

    private fun isOutdated(): Boolean {
        val state = npc.state
        val current = shown

        if (current == null) {
            return state.isDeleted || state.hasBody && bodies.platform.isChunkLoaded(state.location)
        }

        return current.state !== state || !current.body.isIntact
    }

    private val NpcState.hasBody: Boolean
        get() = !isDeleted && isVisible

    private class ShownBody(val body: NpcBody, val state: NpcState)

    private enum class Phase {
        IDLE,
        SCHEDULED,
        RUNNING,
        RUNNING_DIRTY,
    }

    private companion object {
        val log = logger()
    }
}
