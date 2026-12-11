package dev.slne.surf.api.paper.coroutine

import dev.slne.surf.api.paper.util.chunkX
import dev.slne.surf.api.paper.util.chunkZ
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import kotlinx.coroutines.*
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.plugin.Plugin
import java.lang.Runnable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

/**
 * The [PaperDispatchers] of one plugin, safe to use in every phase of the plugin's lifecycle.
 *
 * Lifecycle hooks run in a `runBlocking` on the thread the server calls the phase on. A hook that
 * waits for work dispatched to the thread it blocks would deadlock. While a phase runs inside
 * [lifecycle], its event loop, which the blocked thread runs itself, therefore takes main work:
 *
 * - The main work of the plugin whose phase runs always goes to that phase's loop.
 * - The main work of every other plugin and of surf-api goes to the newest phase whose thread
 *   stands in for the main thread: the global tick thread, or on a regionized server a phase thread
 *   that started while the global region did not tick, until a selection finds the region ticking,
 *   that is, during startup and while the server stops. Such a phase never stands in again, also
 *   not while the server stops. Work the loop already accepted stays there and runs in the phase.
 *   Otherwise the global region runs the work, and a hook must not wait for it.
 *
 * Region and entity work goes to a phase's loop only on the global tick thread of a server without
 * regionized ticking. On a regionized server such as Folia it stays with the region threads, so a
 * hook must not wait for it.
 *
 * Every phase owns its loop. Overlapping phases on different threads, which SurfCanvas starts when
 * a disable phase outlives its timeout, never take each other's own work, and a loop whose phase
 * ended never takes work again. When a phase starts, its loop takes the parked and the Paper-held
 * work that these rules route to it. When the loop ends, the work it accepted and did not run is
 * admitted again, without help from the loop's thread. A phase whose thread is stuck keeps its loop
 * until the phase ends or its owner is closed: the loop holds the work it accepted and keeps taking
 * the work these rules route to it.
 *
 * Each routing decision for a block, from selecting a loop to parking it, handing it to Paper,
 * rejecting it or queuing it in a loop, runs under that block's own monitor, so a stale decision
 * never overwrites a newer one. The decision's effect, which may run plugin code or a dispatcher,
 * runs after the monitor is released. Every writer publishes its change before it scans the other
 * side: a dispatch records its block before it selects, a phase enters its loop before it scans
 * the open dispatchers, a loop leaves the registry before it ends, and a state change is written
 * before the blocks are admitted again. Whichever side comes second sees the first.
 *
 * Work that no phase takes is admitted by the plugin's own [State], because Paper refuses or
 * silently drops the tasks of a plugin that is not enabled: before [enable] work is parked, while
 * enabled it is handed to Paper, from [beginDisable] on it is rejected, and [close] rejects
 * whatever is left. A rejected block is never dropped: its coroutine is cancelled and the block
 * runs on [Dispatchers.IO], where the continuation completes with the cancellation. Each block runs
 * or is rejected exactly once, whichever of Paper's callbacks, a phase, a state change or a retired
 * entity reaches it first.
 *
 * A tick wait ([delayTicks]) bypasses the tickets and the loops: Paper's delayed task resumes the
 * waiting coroutine, and its dispatcher routes the continuation like any other block. A wait is
 * parked before [enable] and cancelled from [beginDisable] on, because Paper drops the delayed
 * tasks of a disabled plugin without calling them.
 *
 * Thread-safe. The owning runtime calls [enable], [beginDisable] and [close] in that order.
 */
@InternalSurfApi
class PluginDispatchers internal constructor(
    private val owner: String,
    private val scheduler: PaperTaskScheduler,
) : PaperDispatchers {

    /**
     * Creates the dispatchers of [plugin], scheduling through Paper.
     */
    constructor(plugin: Plugin) : this(plugin.name, BukkitPaperTaskScheduler(plugin))

    @Volatile
    private var state = State.PARKING

    private val tickets: MutableSet<Ticket> = ConcurrentHashMap.newKeySet()

    private val delays: MutableSet<Delay> = ConcurrentHashMap.newKeySet()

    /**
     * The number of tickets the running loops of this plugin's phases hold now.
     */
    internal val heldByOwnLoops: Int
        get() = loops.ownedBy(this).sumOf { loop -> loop.heldCount }

    init {
        open += this
    }

    override val main: CoroutineDispatcher = TargetDispatcher(Target.Main)

    override val async: CoroutineDispatcher get() = Dispatchers.Default

    override fun region(world: World, chunkX: Int, chunkZ: Int): CoroutineDispatcher {
        return TargetDispatcher(Target.Region(world, chunkX, chunkZ))
    }

    override fun region(location: Location): CoroutineDispatcher {
        return region(location.world, location.chunkX, location.chunkZ)
    }

    override fun entity(entity: Entity): CoroutineDispatcher {
        return TargetDispatcher(Target.Entity(entity))
    }

    /**
     * Hands the work parked so far to Paper, starts the tick waits parked so far and lets later
     * work through.
     */
    fun enable() {
        state = State.ENABLED
        scheduler.observeGlobalRegion()

        for (ticket in tickets) {
            admit(ticket)
        }

        for (delay in delays) {
            admit(delay)
        }
    }

    /**
     * Stops handing work to Paper, which drops the tasks of a disabled plugin, and releases
     * everything Paper still holds: work that a running [lifecycle] phase takes runs there, the
     * rest is rejected. Cancels every tick wait.
     */
    fun beginDisable() {
        state = State.DISABLING

        for (ticket in tickets) {
            admit(ticket)
        }

        for (delay in delays) {
            admit(delay)
        }
    }

    /**
     * Rejects all remaining and all future work, and ends the loops of this plugin's phases that
     * still run.
     */
    fun close() {
        state = State.CLOSED
        open -= this

        for (loop in loops.ownedBy(this)) {
            retireAndReadmit(loop)
        }

        for (ticket in tickets) {
            admit(ticket)
        }

        for (delay in delays) {
            admit(delay)
        }
    }

    /**
     * Runs [phase], a plugin's or surf-api's lifecycle hooks, so that a hook can wait for main work
     * on the thread it blocks.
     *
     * The caller blocks its thread in a `runBlocking`. While [phase] runs, the event loop of that
     * `runBlocking` takes this plugin's main work, and the main work of every other plugin and of
     * surf-api while the thread stands in for the main thread, as the rules of [PluginDispatchers]
     * describe. When the phase starts, the loop takes the parked and the Paper-held work that these
     * rules route to it. When [phase] ends, the loop ends with it, and work it accepted but did not
     * run is admitted again: into the loop of another running phase, or by the plugin's state,
     * which parks it, hands it to Paper or rejects it.
     *
     * Without a [CoroutineDispatcher] in the calling context, [phase] runs directly and no work is
     * rerouted.
     *
     * @param phase the hooks to run.
     * @return the result of [phase].
     */
    suspend fun <T> lifecycle(phase: suspend () -> T): T {
        val interceptor = currentCoroutineContext()[ContinuationInterceptor] as? CoroutineDispatcher
            ?: return phase()

        val loop = createLoop(interceptor)

        try {
            enter(loop)

            return phase()
        } finally {
            retireAndReadmit(loop)
        }
    }

    private fun createLoop(dispatcher: CoroutineDispatcher): LifecycleLoop {
        val onGlobalThread = scheduler.isGlobalTickThread()
        val regionized = scheduler.isRegionized
        val startedIdle = regionized && !scheduler.isGlobalRegionTicking

        return LifecycleLoop(
            owner = this,
            dispatcher = dispatcher,
            thread = Thread.currentThread(),
            isStandingIn = { onGlobalThread || (startedIdle && !scheduler.isGlobalRegionTicking) },
            runsRegionsAndEntities = onGlobalThread && !regionized,
        )
    }

    private fun enter(loop: LifecycleLoop) {
        loops.enter(loop)

        for (dispatchers in open) {
            for (ticket in dispatchers.tickets) {
                dispatchers.admit(ticket)
            }
        }
    }

    /**
     * Runs [block] on the thread that owns [entity], suspending until it has.
     *
     * If the entity is removed before [block] runs, or the plugin is disabled, [block] never runs
     * and the call fails with a [CancellationException].
     */
    @OptIn(ExperimentalContracts::class)
    internal suspend fun <T : Entity, R> runOnEntity(entity: T, block: (T) -> R): R {
        contract {
            callsInPlace(block, InvocationKind.AT_MOST_ONCE)
        }

        val target = Target.Entity(entity)
        if (!target.isDispatchNeeded()) return block(entity)

        return suspendCancellableCoroutine { continuation ->
            val ticket = Ticket(
                target = target,
                run = { continuation.resumeWith(runCatching { block(entity) }) },
                reject = { cause -> continuation.cancel(cause) },
            )

            continuation.invokeOnCancellation { ticket.discard() }
            submit(ticket)
        }
    }

    /**
     * Suspends for [ticks] ticks of the global region, resuming on the dispatcher of the caller.
     *
     * @see delayTicks
     */
    internal suspend fun delayTicksOnGlobalRegion(ticks: Int) {
        delayOn(Target.Main, ticks)
    }

    /**
     * Suspends for [ticks] ticks of the scheduler that owns [target].
     */
    private suspend fun delayOn(target: Target, ticks: Int) {
        suspendCancellableCoroutine { continuation ->
            val delay = Delay(target, ticks, continuation)

            delays += delay
            continuation.invokeOnCancellation { delay.abandon() }
            admit(delay)
        }
    }

    private fun admit(delay: Delay) {
        when (state) {
            State.PARKING -> Unit
            State.ENABLED -> delay.schedule()
            State.DISABLING, State.CLOSED -> {
                delay.cancel(CancellationException("Plugin '$owner' is disabled"))
            }
        }
    }

    private fun submit(ticket: Ticket) {
        tickets += ticket

        if (ticket.isDone) {
            tickets -= ticket

            return
        }

        admit(ticket)
    }

    /**
     * Routes [ticket] into the loop of a running phase, or else according to the current state;
     * safe to call again for the same ticket.
     *
     * The decision runs under the ticket's monitor and selects again when the selected loop ended
     * in the meantime. Its effect, queuing the block on the loop, handing it to Paper or
     * dispatching its rejection, runs after the monitor is released, so no plugin code and no
     * dispatcher runs under it; only read-only Paper checks do. A stale effect is harmless: the
     * queued block checks the route before it runs the ticket, and handing over and claiming are
     * single-shot.
     *
     * @param from if not `null`, routes the ticket only while [from] still holds it.
     */
    private fun admit(ticket: Ticket, from: LifecycleLoop? = null) {
        val effect = synchronized(ticket) {
            if (from != null && ticket.loop !== from) return

            route(ticket)
        }

        effect?.run()
    }

    private fun route(ticket: Ticket): Runnable? {
        while (!ticket.isDone) {
            val loop = loopFor(ticket.target)
            if (loop == null) {
                ticket.leaveLoop()

                return routeByState(ticket)
            }

            if (ticket.loop === loop) return null
            if (ticket.queueIn(loop)) return Runnable { ticket.dispatchIn(loop) }
        }

        return null
    }

    private fun routeByState(ticket: Ticket): Runnable? {
        return when (state) {
            State.PARKING -> null
            State.ENABLED -> Runnable { handToPaper(ticket) }
            State.DISABLING, State.CLOSED -> {
                ticket.rejection(CancellationException("Plugin '$owner' is disabled"))
            }
        }
    }

    private fun loopFor(target: Target): LifecycleLoop? {
        return when (target) {
            Target.Main -> loops.mainLoopFor(this)
            is Target.Region -> loops.regionLoop()
            is Target.Entity -> loops.regionLoop()?.takeIf { scheduler.isAlive(target.entity) }
        }
    }

    /**
     * Whether the calling thread runs the lifecycle phase that takes this plugin's main work.
     */
    private fun isLoopThreadForMain(): Boolean {
        return loops.mainLoopFor(this)?.thread === Thread.currentThread()
    }

    private fun handToPaper(ticket: Ticket) {
        if (!ticket.markHandedToPaper()) return

        try {
            when (val target = ticket.target) {
                Target.Main -> scheduler.runGlobal(ticket::run)
                is Target.Region -> scheduler.runRegion(
                    target.world,
                    target.chunkX,
                    target.chunkZ,
                    ticket::run,
                )

                is Target.Entity -> {
                    val scheduled = scheduler.runEntity(target.entity, ticket::run, ticket::retire)

                    if (!scheduled) {
                        ticket.retire()
                    }
                }
            }
        } catch (exception: RuntimeException) {
            ticket.reject(
                CancellationException("Plugin '$owner' could not schedule a task").apply {
                    initCause(exception)
                },
            )
        }
    }

    private fun Target.isDispatchNeeded(): Boolean {
        return when (this) {
            Target.Main -> !(scheduler.isGlobalTickThread() || isLoopThreadForMain())
            is Target.Region -> !scheduler.isOwnedByCurrentRegion(world, chunkX, chunkZ)
            is Target.Entity -> !(scheduler.isOwnedByCurrentRegion(entity) && scheduler.isAlive(
                entity,
            ))
        }
    }

    /**
     * A dispatcher that sends each block to [target] through this plugin's protocol.
     */
    private inner class TargetDispatcher(
        private val target: Target,
    ) : CoroutineDispatcher(), TickDelayDispatcher {

        override fun isDispatchNeeded(context: CoroutineContext): Boolean {
            return target.isDispatchNeeded()
        }

        override suspend fun delayTicks(ticks: Int) {
            delayOn(target, ticks)
        }

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            submit(
                Ticket(
                    target = target,
                    run = block,
                    reject = { cause ->
                        context.cancel(cause)
                        block.run()
                    },
                ),
            )
        }

        override fun toString(): String = "PaperDispatchers($owner).$target"
    }

    /**
     * One dispatched block on its way to exactly one of: running, or being rejected.
     *
     * [reject] runs on [Dispatchers.IO], never on the thread that rejects, because Paper calls the
     * retired callback in code that must not run user code. Routing decisions take the ticket's
     * monitor; running, rejecting and discarding do not, because Paper calls them on its threads.
     * Claiming releases the ticket from its loop under the loop's monitor. Lock order is always
     * ticket, then loop.
     */
    private inner class Ticket(
        val target: Target,
        run: Runnable,
        reject: (CancellationException) -> Unit,
    ) : LoopTicket {
        private val done = AtomicBoolean()
        private val handedToPaper = AtomicBoolean()

        @Volatile
        private var runAction: Runnable? = run

        @Volatile
        private var rejectAction: ((CancellationException) -> Unit)? = reject

        /**
         * The loop the ticket's block is queued in, or `null` while no loop holds it.
         */
        @Volatile
        var loop: LifecycleLoop? = null

        val isDone: Boolean get() = done.get()

        fun markHandedToPaper(): Boolean = handedToPaper.compareAndSet(false, true)

        /**
         * Routes the ticket to [loop] and has the loop hold it, releasing it from the loop it was
         * routed to before. Called under the ticket's monitor; [dispatchIn] queues the block
         * afterwards.
         *
         * A ticket that was claimed meanwhile, whose claim may have missed the new route, is
         * released again.
         *
         * @return `false` if [loop] ended before it accepted the ticket.
         */
        fun queueIn(loop: LifecycleLoop): Boolean {
            this.loop?.release(this)
            this.loop = loop
            if (!loop.accept(this)) return false

            if (isDone) {
                loop.release(this)
            }

            return true
        }

        /**
         * Forgets the route to a loop. Called under the ticket's monitor.
         */
        fun leaveLoop() {
            loop?.release(this)
            loop = null
        }

        /**
         * Queues the ticket's block on [loop].
         *
         * The block runs the ticket only if the ticket still routes to [loop] and the loop runs on
         * its own thread and has not ended; otherwise the ticket is admitted again. A block on a
         * foreign thread means that the loop's `runBlocking` is gone, so the loop is retired. An
         * entity removed in the meantime retires the ticket, as Paper's entity scheduler would.
         */
        fun dispatchIn(loop: LifecycleLoop) {
            loop.dispatch { runFrom(loop) }
        }

        override fun readmitFrom(loop: LifecycleLoop) {
            admit(this, from = loop)
        }

        private fun runFrom(loop: LifecycleLoop) {
            val entity = (target as? Target.Entity)?.entity

            when {
                this.loop !== loop -> Unit
                Thread.currentThread() !== loop.thread -> {
                    retireAndReadmit(loop)
                    admit(this)
                }

                loop.isEnded -> admit(this)
                entity != null && !scheduler.isAlive(entity) -> retire()
                else -> run()
            }
        }

        fun run() {
            val action = claim()?.first ?: return

            action.run()
        }

        fun retire() {
            reject(CancellationException("The entity of plugin '$owner' was removed"))
        }

        fun reject(cause: CancellationException) {
            rejection(cause)?.run()
        }

        /**
         * Claims the ticket for rejection.
         *
         * @return the effect that dispatches the rejection to [Dispatchers.IO], or `null` if the
         *   ticket was already claimed.
         */
        fun rejection(cause: CancellationException): Runnable? {
            val action = claim()?.second ?: return null

            return Runnable { Dispatchers.IO.dispatch(Dispatchers.IO) { action(cause) } }
        }

        /**
         * Gives up the ticket without running or rejecting it, for a caller that is cancelled.
         */
        fun discard() {
            claim()
        }

        private fun claim(): Pair<Runnable, (CancellationException) -> Unit>? {
            if (!done.compareAndSet(false, true)) return null

            tickets -= this
            loop?.release(this)

            val claimed = checkNotNull(runAction) to checkNotNull(rejectAction)
            runAction = null
            rejectAction = null

            return claimed
        }
    }

    /**
     * One wait for a number of ticks, held until the scheduler of [target] has run them.
     *
     * Ends exactly once: by resuming [continuation], by cancelling it, or because the caller
     * cancelled first. Paper's callbacks and the plugin's state changes race for it.
     */
    private inner class Delay(
        private val target: Target,
        private val ticks: Int,
        private val continuation: CancellableContinuation<Unit>,
    ) {
        private val done = AtomicBoolean()
        private val handedToPaper = AtomicBoolean()

        @Volatile
        private var task: DelayedTask? = null

        /**
         * Hands the wait to Paper once; later calls do nothing.
         */
        fun schedule() {
            if (done.get() || !handedToPaper.compareAndSet(false, true)) return

            try {
                val scheduled = when (target) {
                    Target.Main -> scheduler.runGlobalDelayed(
                        task = this::fire,
                        delayTicks = ticks.toLong(),
                    )

                    is Target.Region -> scheduler.runRegionDelayed(
                        world = target.world,
                        chunkX = target.chunkX,
                        chunkZ = target.chunkZ,
                        task = this::fire,
                        delayTicks = ticks.toLong(),
                    )

                    is Target.Entity -> scheduler.runEntityDelayed(
                        entity = target.entity,
                        task = this::fire,
                        retired = this::retire,
                        delayTicks = ticks.toLong(),
                    )
                }

                if (scheduled == null) {
                    retire()

                    return
                }

                task = scheduled

                if (done.get()) {
                    scheduled.cancel()
                }
            } catch (exception: RuntimeException) {
                cancel(
                    CancellationException("Plugin '$owner' could not schedule a task").apply {
                        initCause(exception)
                    },
                )
            }
        }

        fun fire() {
            if (!finish()) return

            continuation.resume(Unit)
        }

        fun retire() {
            cancel(CancellationException("The entity of plugin '$owner' was removed"))
        }

        fun cancel(cause: CancellationException) {
            if (!finish()) return

            task?.cancel()
            continuation.cancel(cause)
        }

        /**
         * Ends the wait for a caller that was cancelled.
         */
        fun abandon() {
            finish()
            task?.cancel()
        }

        private fun finish(): Boolean {
            if (!done.compareAndSet(false, true)) return false

            delays -= this

            return true
        }
    }

    private sealed interface Target {
        data object Main : Target
        data class Region(val world: World, val chunkX: Int, val chunkZ: Int) : Target
        data class Entity(val entity: org.bukkit.entity.Entity) : Target
    }

    private enum class State {
        PARKING,
        ENABLED,
        DISABLING,
        CLOSED
    }

    private companion object {

        /**
         * The loops of every running lifecycle phase, shared by every plugin's dispatchers because
         * a phase may take the main work of every plugin.
         */
        private val loops = LifecycleLoops()

        /**
         * Every instance that is not closed, so a phase can route their work.
         */
        private val open: MutableSet<PluginDispatchers> = ConcurrentHashMap.newKeySet()

        /**
         * Ends [loop] and admits the work it accepted and did not run again, also that of closed
         * dispatchers.
         */
        private fun retireAndReadmit(loop: LifecycleLoop) {
            for (ticket in loops.retire(loop)) {
                ticket.readmitFrom(loop)
            }
        }
    }
}
