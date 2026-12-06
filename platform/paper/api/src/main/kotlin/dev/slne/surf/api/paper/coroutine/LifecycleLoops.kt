package dev.slne.surf.api.paper.coroutine

import kotlinx.coroutines.CoroutineDispatcher
import java.util.concurrent.atomic.AtomicReference

/**
 * Work that a [LifecycleLoop] accepted and hands back when it ends.
 */
internal interface LoopTicket {

    /**
     * Admits the work again if [loop] still holds it. Called after [loop] ended.
     */
    fun readmitFrom(loop: LifecycleLoop)
}

/**
 * The event loop of one lifecycle phase that blocks [thread], and which work it takes.
 *
 * The loop keeps every ticket it accepted until [release] forgets it or the loop ends.
 * [accept] and [end] share the loop's monitor: once [end] ran, every [accept] fails, and [end]
 * returns every ticket accepted before. Ending a loop therefore recovers its work without
 * [thread], which may be stuck.
 *
 * @property owner the [PluginDispatchers] that entered the phase, compared by identity only.
 * @property runsRegionsAndEntities whether the loop takes region and entity work.
 */
internal class LifecycleLoop(
    val owner: Any,
    private val dispatcher: CoroutineDispatcher,
    val thread: Thread,
    private val isStandingIn: () -> Boolean,
    val runsRegionsAndEntities: Boolean,
) {
    private val accepted = HashSet<LoopTicket>()

    @Volatile
    private var hasStoppedStandingIn = false

    /**
     * Whether [end] ran. Set after the loop left [LifecycleLoops], so a selection that starts once
     * this reads `true` never returns the loop.
     */
    @Volatile
    var isEnded = false
        private set

    /**
     * The number of tickets the loop holds now.
     */
    val heldCount: Int
        get() = synchronized(this) { accepted.size }

    /**
     * Returns whether the loop takes the main work of every plugin, not only that of [owner].
     *
     * Reading the stand-in predicate and latching its loss is atomic under the loop's monitor:
     * once a call finds that the loop does not stand in, every call that starts afterwards or
     * waited for that call returns `false`. The answer therefore only ever changes from `true` to
     * `false`. The predicate runs no plugin code and takes at most a leaf monitor, one whose
     * holder never waits for a ticket or loop monitor.
     */
    fun standsInForMain(): Boolean {
        if (hasStoppedStandingIn) return false

        synchronized(this) {
            if (hasStoppedStandingIn) return false
            if (isStandingIn()) return true

            hasStoppedStandingIn = true

            return false
        }
    }

    /**
     * Records [ticket] as held by the loop.
     *
     * @return `false` if the loop has ended; the ticket is then not recorded.
     */
    fun accept(ticket: LoopTicket): Boolean {
        synchronized(this) {
            if (isEnded) return false

            accepted += ticket

            return true
        }
    }

    /**
     * Queues [block] on the loop's event loop. Call it without holding any monitor: a dispatcher
     * may run [block] in place.
     */
    fun dispatch(block: Runnable) {
        dispatcher.dispatch(dispatcher, block)
    }

    /**
     * Forgets [ticket], which ran, was rejected or moved elsewhere.
     */
    fun release(ticket: LoopTicket) {
        synchronized(this) {
            accepted -= ticket
        }
    }

    /**
     * Ends the loop; idempotent.
     *
     * @return the tickets the loop accepted and did not release, each returned once.
     */
    fun end(): List<LoopTicket> {
        synchronized(this) {
            isEnded = true
            val held = ArrayList(accepted)
            accepted.clear()

            return held
        }
    }
}

/**
 * The [LifecycleLoop]s of every running lifecycle phase in the JVM, in entry order.
 *
 * The registry is one immutable array that [enter] and [retire] replace. Each selection reads one
 * array and returns its newest matching loop. [retire] removes a loop before it ends it: a
 * selection that starts after the loop reads as ended never returns it, and one that raced the
 * removal finds the loop's [LifecycleLoop.accept] closed.
 *
 * The stand-in status of a loop is live, but only ever turns from `true` to `false`. A selection
 * that consults it selects again if the array was replaced meanwhile, so it sees one membership
 * throughout and takes effect at its last stand-in read. A stand-in read of a discarded attempt
 * still latches a loss, because the loop did stop standing in. A selection in an empty registry
 * costs one volatile read.
 *
 * Thread-safe.
 */
internal class LifecycleLoops {
    private val loops = AtomicReference(NO_LOOPS)

    /**
     * Adds [loop] as the newest loop. A loop enters at most once.
     */
    fun enter(loop: LifecycleLoop) {
        loops.updateAndGet { current -> current + loop }
    }

    /**
     * Removes [loop] from the registry, then ends it; idempotent.
     *
     * @return the tickets [loop] still held, which the caller admits again.
     */
    fun retire(loop: LifecycleLoop): List<LoopTicket> {
        loops.updateAndGet { current -> current.without(loop) }

        return loop.end()
    }

    /**
     * Selects the loop for the main work of [owner]: the newest loop of [owner], else the newest
     * loop that stands in for the main thread.
     *
     * @return the loop, or `null` if no loop takes the work.
     */
    fun mainLoopFor(owner: Any): LifecycleLoop? {
        while (true) {
            val snapshot = loops.get()
            if (snapshot.isEmpty()) return null

            val owned = snapshot.lastOrNull { loop -> loop.owner === owner }
            if (owned != null) return owned

            val standingIn = snapshot.lastOrNull { loop -> loop.standsInForMain() }
            if (loops.get() === snapshot) return standingIn
        }
    }

    /**
     * Selects the newest loop that takes region and entity work.
     *
     * @return the loop, or `null` if no loop takes the work.
     */
    fun regionLoop(): LifecycleLoop? {
        return loops.get().lastOrNull { loop -> loop.runsRegionsAndEntities }
    }

    /**
     * Returns the loops of [owner] in the registry now.
     */
    fun ownedBy(owner: Any): List<LifecycleLoop> {
        return loops.get().filter { loop -> loop.owner === owner }
    }

    private fun Array<LifecycleLoop>.without(loop: LifecycleLoop): Array<LifecycleLoop> {
        if (none { candidate -> candidate === loop }) return this

        val remaining = filter { candidate -> candidate !== loop }
        if (remaining.isEmpty()) return NO_LOOPS

        return remaining.toTypedArray()
    }

    private companion object {
        val NO_LOOPS = emptyArray<LifecycleLoop>()
    }
}
