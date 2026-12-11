package dev.slne.surf.api.paper.coroutine

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.bukkit.World
import org.bukkit.entity.Entity
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.RepeatedTest
import org.junit.jupiter.api.Test
import java.lang.Runnable
import java.lang.management.ManagementFactory
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.*

class PluginDispatchersTest {

    private val scheduler = FakePaperTaskScheduler()
    private val dispatchers = PluginDispatchers("test", scheduler)
    private val otherDispatchers = ConcurrentLinkedQueue<PluginDispatchers>()
    private val phases = ConcurrentLinkedQueue<Phase>()
    private var globalRegion: GlobalRegion? = null
    private val failures = ConcurrentLinkedQueue<Throwable>()
    private val scope = CoroutineScope(
        SupervisorJob() + CoroutineExceptionHandler { _, failure -> failures += failure },
    )

    @AfterEach
    fun close() {
        scope.cancel()
        dispatchers.close()

        for (other in otherDispatchers) {
            other.close()
        }

        globalRegion?.stop()

        for (phase in phases) {
            phase.end()
        }
    }

    @Test
    fun `work dispatched before enable waits for enable`() = runBlocking {
        val result = scope.async(dispatchers.main) { "ran" }

        scheduler.drain()
        assertFalse(result.isCompleted)

        dispatchers.enable()
        scheduler.drain()
        assertEquals("ran", withTimeout(TIMEOUT) { result.await() })
    }

    @Test
    fun `work dispatched after disable is cancelled and finishes off the server thread`() = runBlocking {
        dispatchers.enable()
        dispatchers.beginDisable()
        var resumed = false

        val job = scope.launch(dispatchers.main) { resumed = true }

        withTimeout(TIMEOUT) { job.join() }
        assertTrue(job.isCancelled)
        assertFalse(resumed)
    }

    @Test
    fun `work Paper holds when the plugin disables is released, not lost`() = runBlocking {
        dispatchers.enable()
        val job = scope.launch(dispatchers.main) { }
        awaitQueued(1)

        // Paper drops a disabled plugin's tasks without calling them; nothing drains the queue.
        dispatchers.beginDisable()

        withTimeout(TIMEOUT) { job.join() }
        assertTrue(job.isCancelled)
    }

    @Test
    fun `a scheduler that refuses the task cancels the coroutine instead of throwing`() = runBlocking {
        dispatchers.enable()
        scheduler.refuse = true

        val job = scope.launch(dispatchers.main) { }

        withTimeout(TIMEOUT) { job.join() }
        assertTrue(job.isCancelled)
    }

    @Test
    fun `a retired entity cancels the work, which never runs, and not on the retiring thread`() = runBlocking {
        dispatchers.enable()
        val entity = fakeEntity()
        var ran = false
        val rejectionThread = CompletableThread()

        val job = scope.launch(dispatchers.entity(entity)) { ran = true }
        job.invokeOnCompletion { rejectionThread.record() }
        awaitQueued(1)

        scheduler.retire(entity)

        withTimeout(TIMEOUT) { job.join() }
        assertTrue(job.isCancelled)
        assertFalse(ran)
        assertNotSame(scheduler.retiringThread, rejectionThread.await())
    }

    @Test
    fun `an entity that is already retired cancels the work`() = runBlocking {
        dispatchers.enable()
        val entity = fakeEntity()
        scheduler.retiredBeforehand += entity

        val job = scope.launch(dispatchers.entity(entity)) { }

        withTimeout(TIMEOUT) { job.join() }
        assertTrue(job.isCancelled)
    }

    @Test
    fun `withEntity never runs its block once the entity is retired`() = runBlocking {
        dispatchers.enable()
        val entity = fakeEntity()
        var ran = false

        val call = scope.async(PaperDispatchersElement(dispatchers)) {
            entity.withEntity { ran = true }
        }
        awaitQueued(1)
        scheduler.retire(entity)

        assertFailsWith<CancellationException> { withTimeout(TIMEOUT) { call.await() } }
        assertFalse(ran)
    }

    @Test
    fun `withEntity runs its block on the entity's thread and returns the result`() = runBlocking {
        dispatchers.enable()
        val entity = fakeEntity()

        val call = scope.async(PaperDispatchersElement(dispatchers)) {
            entity.withEntity { "done" }
        }
        awaitQueued(1)
        scheduler.drain()

        assertEquals("done", withTimeout(TIMEOUT) { call.await() })
    }

    @Test
    fun `a lifecycle hook can wait for work that needs the thread it blocks`() {
        dispatchers.enable()
        val hookThread = Thread.currentThread()
        scheduler.globalThread = hookThread

        val ranOn = runBlocking {
            dispatchers.lifecycle {
                scope.async(Dispatchers.Default) {
                    withContext(dispatchers.main) { Thread.currentThread() }
                }.await()
            }
        }

        assertSame(hookThread, ranOn)
    }

    @Test
    fun `an enable hook can wait for work parked during load`() {
        scheduler.globalThread = Thread.currentThread()
        val parked = runBlocking(Dispatchers.Default) {
            scope.async(dispatchers.main) { Thread.currentThread() }
        }
        assertFalse(parked.isCompleted)
        assertEquals(0, scheduler.queued)

        val ranOn = runBlocking {
            dispatchers.lifecycle {
                dispatchers.enable()
                withTimeout(TIMEOUT) { parked.await() }
            }
        }

        assertSame(scheduler.globalThread, ranOn)
    }

    @Test
    fun `a lifecycle hook can wait for work already handed to Paper`() {
        dispatchers.enable()
        val handedOver = scope.async(dispatchers.main) { Thread.currentThread() }
        awaitQueued(1)
        scheduler.globalThread = Thread.currentThread()

        val ranOn = runBlocking {
            dispatchers.lifecycle { withTimeout(TIMEOUT) { handedOver.await() } }
        }

        assertSame(scheduler.globalThread, ranOn)
    }

    @Test
    fun `a hook can wait for main work another plugin's dispatchers dispatched`() {
        val other = PluginDispatchers("other", scheduler)
        other.enable()
        scheduler.globalThread = Thread.currentThread()

        try {
            val ranOn = runBlocking {
                dispatchers.lifecycle {
                    scope.async(Dispatchers.Default) {
                        withContext(other.main) { Thread.currentThread() }
                    }.await()
                }
            }
            assertSame(scheduler.globalThread, ranOn)
        } finally {
            other.close()
        }
    }

    @Test
    fun `a regionized phase runs its own main work although its thread does not tick`() {
        scheduler.isRegionized = true
        val phaseThread = Thread.currentThread()

        val ranOn = runBlocking {
            dispatchers.lifecycle {
                dispatchers.enable()
                scope.async(Dispatchers.Default) {
                    withContext(dispatchers.main) { Thread.currentThread() }
                }.await()
            }
        }

        assertSame(phaseThread, ranOn)
    }

    @Test
    fun `entity work routed into a lifecycle phase is retired if the entity is removed before it runs`() {
        dispatchers.enable()
        scheduler.globalThread = Thread.currentThread()
        val entity = fakeEntity()
        var ran = false

        runBlocking {
            dispatchers.lifecycle {
                // Removed after the work is routed into the loop, but before the loop runs it.
                val job = withContext(Dispatchers.Default) {
                    scope.launch(dispatchers.entity(entity)) { ran = true }.also {
                        scheduler.retiredBeforehand += entity
                    }
                }
                withTimeout(TIMEOUT) { job.join() }
                assertTrue(job.isCancelled)
            }
        }

        assertFalse(ran)
    }

    @RepeatedTest(25)
    fun `running, retiring and disabling race for each block, which completes exactly once`() = runBlocking {
        dispatchers.enable()
        val entity = fakeEntity()
        val completions = AtomicInteger()
        val handlersRan = CountDownLatch(RACE_ROUNDS)
        val runs = AtomicInteger()

        val jobs = List(RACE_ROUNDS) {
            val job = scope.launch(dispatchers.entity(entity)) { runs.incrementAndGet() }
            job.invokeOnCompletion {
                completions.incrementAndGet()
                handlersRan.countDown()
            }

            job
        }
        awaitQueued(RACE_ROUNDS)

        val racers = listOf(
            Thread { scheduler.drain() },
            Thread { scheduler.retire(entity) },
            Thread { dispatchers.beginDisable() },
        )

        for (racer in racers) {
            racer.start()
        }

        for (racer in racers) {
            racer.join()
        }

        withTimeout(TIMEOUT) {
            for (job in jobs) {
                job.join()
            }
        }
        // join returns once a job is final; its completion handlers may still be running on the
        // thread that completed it.
        assertTrue(handlersRan.await(TIMEOUT, TimeUnit.MILLISECONDS))
        assertTrue(failures.isEmpty(), "a block ran or was rejected twice: ${failures.toList()}")
        assertEquals(RACE_ROUNDS, completions.get())
        assertEquals(RACE_ROUNDS, runs.get() + jobs.count { it.isCancelled })
    }

    @Test
    fun `a disable phase off the ticking global thread runs its own plugin's main work`() {
        scheduler.isRegionized = true
        scheduler.isGlobalRegionTicking = true
        dispatchers.enable()
        val phaseThread = Thread.currentThread()

        val ranOn = runBlocking {
            dispatchers.lifecycle {
                dispatchers.beginDisable()
                scope.async(Dispatchers.Default) {
                    withContext(dispatchers.main) { Thread.currentThread() }
                }.await()
            }
        }

        assertSame(phaseThread, ranOn)
    }

    @Test
    fun `a phase off the ticking global thread leaves other plugins' main work to Paper`() {
        scheduler.isRegionized = true
        scheduler.isGlobalRegionTicking = true
        val region = startGlobalRegion(drainsContinuously = false)
        val (other) = openEnabledDispatchers("other")
        dispatchers.enable()
        val handedOver = scope.async(other.main) { Thread.currentThread() }
        awaitQueued(1)

        val ranInPhase = runBlocking {
            dispatchers.lifecycle {
                withTimeoutOrNull(PUMP_TIME) { handedOver.await() }
            }
        }
        region.tick()

        assertNull(ranInPhase, "the phase ran another plugin's main work")
        assertSame(region.thread, awaitResult(handedOver))
    }

    @Test
    fun `before the global region ticks a phase runs another plugin's main work`() {
        scheduler.isRegionized = true
        val (other) = openEnabledDispatchers("other")
        val phaseThread = Thread.currentThread()

        val ranOn = runBlocking {
            dispatchers.lifecycle {
                scope.async(Dispatchers.Default) {
                    withContext(other.main) { Thread.currentThread() }
                }.await()
            }
        }

        assertSame(phaseThread, ranOn)
    }

    @Test
    fun `overlapping phases run their own plugin's main work and the newest phase runs the rest`() {
        scheduler.isRegionized = true
        val (a, b, c) = openEnabledDispatchers("a", "b", "c")
        val phaseA = startPhase(a, "phase-a")
        val phaseB = startPhase(b, "phase-b")

        assertSame(phaseA.thread, ranOnMain(a))
        assertSame(phaseB.thread, ranOnMain(b))
        assertSame(phaseB.thread, ranOnMain(c))
    }

    @Test
    fun `a phase keeps its own main work when an older phase ends first`() {
        scheduler.isRegionized = true
        val (a, b) = openEnabledDispatchers("a", "b")
        val phaseA = startPhase(a, "phase-a")
        val phaseB = startPhase(b, "phase-b")

        phaseA.end()
        val ranOn = phaseB.hook {
            withContext(Dispatchers.Default) {
                withContext(b.main) { Thread.currentThread() }
            }
        }

        assertSame(phaseB.thread, ranOn)
    }

    @Test
    fun `when the newest phase ends the older phase runs the main work of other plugins again`() {
        scheduler.isRegionized = true
        val (a, b, c) = openEnabledDispatchers("a", "b", "c")
        val phaseA = startPhase(a, "phase-a")
        val phaseB = startPhase(b, "phase-b")

        phaseB.end()

        assertSame(phaseA.thread, ranOnMain(c))
    }

    @Test
    fun `a finished phase never takes main work again`() {
        scheduler.isRegionized = true
        val (a, b, c) = openEnabledDispatchers("a", "b", "c")
        val phaseA = startPhase(a, "phase-a")
        val phaseB = startPhase(b, "phase-b")
        phaseA.end()
        phaseB.end()
        startPhase(c, "phase-c").end()

        val handedOver = scope.async(c.main) { Thread.currentThread() }
        awaitQueued(1)
        scheduler.drain()

        assertSame(Thread.currentThread(), awaitResult(handedOver))
    }

    @Test
    fun `nested phases on the global tick thread run each main block once on that thread`() {
        val tickThread = Thread.currentThread()
        scheduler.globalThread = tickThread
        val (a, b, c) = openEnabledDispatchers("a", "b", "c")
        val runs = AtomicInteger()

        val ranOn = runBlocking {
            a.lifecycle {
                val pending = b.lifecycle {
                    withContext(Dispatchers.Default) {
                        listOf(a, c).map { owner ->
                            scope.async(owner.main) {
                                runs.incrementAndGet()
                                Thread.currentThread()
                            }
                        }
                    }
                }
                withTimeout(TIMEOUT) { pending.awaitAll() }
            }
        }

        assertEquals(listOf(tickThread, tickThread), ranOn)
        assertEquals(2, runs.get())
        assertTrue(failures.isEmpty(), "a block ran twice: ${failures.toList()}")
    }

    @Test
    fun `closing a plugin during its phase rejects its later main work`() {
        scheduler.isRegionized = true
        val (a) = openEnabledDispatchers("a")
        val phaseA = startPhase(a, "phase-a")
        var ran = false

        a.close()
        val job = scope.launch(a.main) { ran = true }
        runBlocking { withTimeout(TIMEOUT) { job.join() } }
        phaseA.end()

        assertTrue(job.isCancelled)
        assertFalse(ran)
        assertNull(phaseA.failure)
    }

    @Test
    fun `a phase started by a hook that blocks its thread runs other plugins' main work`() {
        scheduler.isRegionized = true
        val (a, b, c) = openEnabledDispatchers("a", "b", "c")
        val phaseA = startPhase(a, "phase-a")
        var ranOn: Thread? = null
        val phaseThreadB = Thread(
            {
                ranOn = runBlocking {
                    b.lifecycle {
                        withContext(Dispatchers.Default) {
                            withContext(c.main) { Thread.currentThread() }
                        }
                    }
                }
            },
            "phase-b",
        )

        phaseA.hook {
            phaseThreadB.start()
            phaseThreadB.join(TIMEOUT)
        }

        assertSame(phaseThreadB, ranOn)
    }

    @RepeatedTest(25)
    fun `overlapping phases and closing race for main work, which completes once`() = runBlocking {
        scheduler.isRegionized = true
        scheduler.isGlobalRegionTicking = true
        val region = startGlobalRegion(drainsContinuously = true)
        val (a, b, c) = openEnabledDispatchers("a", "b", "c")
        val isCycling = AtomicBoolean(true)
        val cyclers = listOf("a" to a, "b" to b).map { (name, owner) ->
            Thread(
                {
                    try {
                        while (isCycling.get()) {
                            runBlocking { owner.lifecycle { delay(1) } }
                        }
                    } catch (failure: Throwable) {
                        failures += failure
                    }
                },
                "cycler-$name",
            )
        }
        val runs = ConcurrentLinkedQueue<Pair<PluginDispatchers, Thread>>()
        val completions = AtomicInteger()
        val handlersRan = CountDownLatch(RACE_ROUNDS)
        val owners = listOf(a, b, c)

        for (cycler in cyclers) {
            cycler.start()
        }

        val jobs = List(RACE_ROUNDS) { index ->
            val owner = owners[index % owners.size]
            val job = scope.launch(owner.main) { runs += owner to Thread.currentThread() }
            job.invokeOnCompletion {
                completions.incrementAndGet()
                handlersRan.countDown()
            }

            job
        }

        isCycling.set(false)

        for (cycler in cyclers) {
            cycler.join(TIMEOUT)
            assertFalse(cycler.isAlive, "${cycler.name} did not stop")
        }

        withTimeout(TIMEOUT) {
            for (job in jobs) {
                job.join()
            }
        }

        assertTrue(handlersRan.await(TIMEOUT, TimeUnit.MILLISECONDS))

        for (owner in owners) {
            owner.close()
        }

        assertTrue(failures.isEmpty(), "a block ran or was rejected twice: ${failures.toList()}")
        assertEquals(RACE_ROUNDS, completions.get())
        assertEquals(RACE_ROUNDS, runs.size + jobs.count { it.isCancelled })

        val threadsByOwner = runs.groupBy({ it.first }, { it.second })
        val (threadA, threadB) = cyclers
        assertTrue(
            threadsByOwner[a].orEmpty().all { it === threadA || it === region.thread },
            "main work of a ran on ${threadsByOwner[a].orEmpty().toSet()}",
        )
        assertTrue(
            threadsByOwner[b].orEmpty().all { it === threadB || it === region.thread },
            "main work of b ran on ${threadsByOwner[b].orEmpty().toSet()}",
        )
        assertTrue(
            threadsByOwner[c].orEmpty().all { it === region.thread },
            "main work of c ran on ${threadsByOwner[c].orEmpty().toSet()}",
        )
    }

    @Test
    fun `parked main work admitted while its owner's phase enters runs in that phase`() {
        assertAdmissionRacingPhaseEntryRunsInPhase(isOwnerEnabled = false)
    }

    @Test
    fun `main work handed to a stalled Paper while its owner's phase enters runs in that phase`() {
        assertAdmissionRacingPhaseEntryRunsInPhase(isOwnerEnabled = true)
    }

    @Test
    fun `a phase stops standing in for good once it finds the global region ticking`() {
        scheduler.isRegionized = true
        val (a, other) = openEnabledDispatchers("a", "other")
        val phaseA = startPhase(a, "phase-a")

        scheduler.isGlobalRegionTicking = true
        val whileTicking = scope.async(other.main) { Thread.currentThread() }
        val ranWhileTicking = phaseA.hook {
            withTimeoutOrNull(PUMP_TIME) { whileTicking.await() }
        }
        scheduler.isGlobalRegionTicking = false
        val afterTicking = scope.async(other.main) { Thread.currentThread() }
        val ranAfterTicking = phaseA.hook {
            withTimeoutOrNull(PUMP_TIME) { afterTicking.await() }
        }

        assertNull(ranWhileTicking, "the phase ran another plugin's main work while it ticked")
        assertNull(ranAfterTicking, "the phase stood in again once the global region stopped")
        assertEquals(2, scheduler.queued)
    }

    @Test
    fun `main work selected across its phase's entry and the first tick runs in that phase`() {
        scheduler.isRegionized = true
        val (a) = openEnabledDispatchers("a")
        startPhase(a, "phase-a")
        val owner = PluginDispatchers("owner", scheduler)
        otherDispatchers += owner
        owner.enable()
        owner.beginDisable()
        val ranOn = CompletableThread()
        val dispatching = Thread(
            { owner.main.dispatch(EmptyCoroutineContext, Runnable { ranOn.record() }) },
            "dispatching",
        )
        val pausedRead = scheduler.pauseTickingReadOn(dispatching)
        val phase = Phase(owner, "phase-owner")
        phases += phase

        dispatching.start()
        pausedRead.awaitReached()
        phase.begin()
        awaitEnteredOrBlocked(phase, lockOwner = dispatching)
        scheduler.isGlobalRegionTicking = true
        pausedRead.release()
        dispatching.join(TIMEOUT)
        assertFalse(dispatching.isAlive, "the dispatch did not finish")
        phase.awaitEntered()

        assertSame(phase.thread, ranOn.await(), "the work did not run in the owner's phase")
    }

    @Test
    fun `a selection never finds a phase standing in after a concurrent one found it not`() {
        scheduler.isRegionized = true
        val (x, first, second) = openEnabledDispatchers("x", "first", "second")
        val phase = startPhase(x, "phase-x")
        scheduler.isGlobalRegionTicking = true
        val dispatchingFirst = Thread(
            { first.main.dispatch(EmptyCoroutineContext, Runnable { }) },
            "dispatching-first",
        )
        val pausedRead = scheduler.pauseTickingReadOn(dispatchingFirst)

        dispatchingFirst.start()
        pausedRead.awaitReached()
        scheduler.isGlobalRegionTicking = false
        val secondRanOn = AtomicReference<Thread?>()
        val dispatchingSecond = Thread(
            {
                second.main.dispatch(
                    EmptyCoroutineContext,
                    Runnable { secondRanOn.set(Thread.currentThread()) },
                )
            },
            "dispatching-second",
        )
        dispatchingSecond.start()
        awaitFinishedOrBlocked(dispatchingSecond, lockOwner = dispatchingFirst)
        pausedRead.release()
        dispatchingFirst.join(TIMEOUT)
        dispatchingSecond.join(TIMEOUT)
        assertFalse(dispatchingFirst.isAlive || dispatchingSecond.isAlive, "a dispatch hung")
        phase.hook { delay(PUMP_TIME) }

        assertNotSame(phase.thread, secondRanOn.get(), "the phase stood in after it was latched")
        assertEquals(2, scheduler.queued, "both blocks must be handed to Paper")
    }

    @Test
    fun `a state change does not wait for work being handed to Paper`() {
        dispatchers.enable()
        val pausedRun = scheduler.pauseNextGlobalRun()
        val job = AtomicReference<Job?>()
        val runs = AtomicInteger()
        val dispatching = Thread(
            { job.set(scope.launch(dispatchers.main) { runs.incrementAndGet() }) },
            "dispatching",
        )
        val disabling = Thread(
            {
                dispatchers.beginDisable()
                pausedRun.release()
            },
            "disabling",
        )

        dispatching.start()
        pausedRun.awaitReached()
        disabling.start()
        disabling.join(RECOVERY_TIME)
        val hasDisabledMeanwhile = !disabling.isAlive
        pausedRun.release()
        disabling.join(TIMEOUT)
        dispatching.join(TIMEOUT)
        scheduler.drain()
        val launched = assertNotNull(job.get(), "the dispatch did not finish")
        runBlocking { withTimeout(TIMEOUT) { launched.join() } }

        assertTrue(hasDisabledMeanwhile, "beginDisable waited for the hand-over to Paper")
        assertTrue(failures.isEmpty(), "a block ran or was rejected twice: ${failures.toList()}")
        assertEquals(1, runs.get() + if (launched.isCancelled) 1 else 0)
    }

    @Test
    fun `cancelled entity work is not held by the loop it was admitted to`() {
        dispatchers.enable()
        val entity = fakeEntity()
        val phase = Phase(dispatchers, "phase")
        phases += phase
        scheduler.globalThread = phase.thread
        phase.start()
        val pausedCheck = scheduler.pauseNextAliveCheck()

        val call = scope.async(PaperDispatchersElement(dispatchers)) { entity.withEntity { } }
        pausedCheck.awaitReached()
        call.cancel()
        pausedCheck.release()
        runBlocking { withTimeout(TIMEOUT) { call.join() } }

        assertTrue(
            awaitNoneHeld(dispatchers),
            "the loop still holds the cancelled work: ${dispatchers.heldByOwnLoops}",
        )
    }

    @Test
    fun `closing the owner of a stuck phase recovers the work its loop accepted`() {
        scheduler.isRegionized = true
        val (phaseOwner, closed, bystander) = openEnabledDispatchers(
            "phase-owner",
            "closed",
            "bystander",
        )
        val gate = CountDownLatch(1)
        val phase = Phase(phaseOwner, "phase", gate)
        phases += phase
        phase.start()
        closed.close()

        try {
            val closedJob = scope.launch(closed.main) { }
            val bystanderJob = scope.launch(bystander.main) { }
            assertEquals(0, scheduler.queued, "the stuck phase did not take the work")

            phaseOwner.close()
            val recovered = runBlocking { withTimeoutOrNull(RECOVERY_TIME) { closedJob.join() } }

            assertNotNull(recovered, "the closed plugin's work stayed in the stuck loop")
            assertTrue(closedJob.isCancelled)
            assertFalse(bystanderJob.isCompleted)
            assertEquals(1, scheduler.queued, "the bystander's work was not handed to Paper")
        } finally {
            gate.countDown()
        }
    }

    @RepeatedTest(25)
    fun `main work of closed and open plugins completes once as a phase retires`() = runBlocking {
        scheduler.isRegionized = true
        startGlobalRegion(drainsContinuously = true)
        val (phaseOwner, closed, open) = openEnabledDispatchers("phase-owner", "closed", "open")
        closed.close()
        startPhase(phaseOwner, "phase")
        val jobs = ConcurrentLinkedQueue<Job>()
        val runs = AtomicInteger()
        val completions = AtomicInteger()
        val handlersRan = CountDownLatch(RACE_ROUNDS)
        val dispatching = Thread(
            {
                try {
                    for (index in 0 until RACE_ROUNDS) {
                        val owner = if (index % 2 == 0) closed else open
                        val job = scope.launch(owner.main) { runs.incrementAndGet() }
                        job.invokeOnCompletion {
                            completions.incrementAndGet()
                            handlersRan.countDown()
                        }
                        jobs += job
                    }
                } catch (failure: Throwable) {
                    failures += failure
                }
            },
            "dispatching",
        )
        val closing = Thread({ phaseOwner.close() }, "closing")
        val racers = listOf(dispatching, closing)

        for (racer in racers) {
            racer.start()
        }

        for (racer in racers) {
            racer.join(TIMEOUT)
            assertFalse(racer.isAlive, "${racer.name} did not finish")
        }

        withTimeout(TIMEOUT) {
            for (job in jobs) {
                job.join()
            }
        }

        assertTrue(handlersRan.await(TIMEOUT, TimeUnit.MILLISECONDS))
        assertTrue(failures.isEmpty(), "a block ran or was rejected twice: ${failures.toList()}")
        assertEquals(RACE_ROUNDS, completions.get())
        assertEquals(RACE_ROUNDS, runs.get() + jobs.count { it.isCancelled })
    }

    /**
     * Pauses a dispatch of an owner's main work inside a selection that finds no loop, lets the
     * owner's phase enter and scan meanwhile, and requires the work to run in that phase while it
     * is still running.
     */
    private fun assertAdmissionRacingPhaseEntryRunsInPhase(isOwnerEnabled: Boolean) {
        scheduler.isRegionized = true
        val (bystander) = openEnabledDispatchers("bystander")
        startPhase(bystander, "phase-bystander")
        val owner = PluginDispatchers("owner", scheduler)
        otherDispatchers += owner

        if (isOwnerEnabled) {
            owner.enable()
        }

        val ranOn = CompletableThread()
        val dispatching = Thread(
            { owner.main.dispatch(EmptyCoroutineContext, Runnable { ranOn.record() }) },
            "dispatching",
        )
        val pausedRead = scheduler.pauseTickingReadOn(dispatching)
        val gate = CountDownLatch(1)
        val phase = Phase(owner, "phase-owner", gate)
        phases += phase

        dispatching.start()
        pausedRead.awaitReached()
        phase.begin()
        awaitEnteredOrBlocked(phase, lockOwner = dispatching)
        pausedRead.release()
        dispatching.join(TIMEOUT)
        assertFalse(dispatching.isAlive, "the dispatch did not finish")
        gate.countDown()
        phase.awaitEntered()

        assertSame(phase.thread, ranOn.await(), "the work did not run in the owner's phase")
        assertTrue(phase.thread.isAlive, "the phase ended before the work ran")
        assertNull(phase.failure)
    }

    private fun awaitNoneHeld(owner: PluginDispatchers): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(RECOVERY_TIME)

        while (owner.heldByOwnLoops > 0) {
            if (System.nanoTime() >= deadline) return false

            Thread.onSpinWait()
        }

        return true
    }

    private fun awaitEnteredOrBlocked(phase: Phase, lockOwner: Thread) {
        val threads = ManagementFactory.getThreadMXBean()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT)

        while (!phase.isEntered) {
            val info = threads.getThreadInfo(phase.thread.threadId())
            if (info != null && info.lockOwnerId == lockOwner.threadId()) return

            check(System.nanoTime() < deadline) {
                "${phase.thread.name} neither entered nor waited for ${lockOwner.name}"
            }

            Thread.onSpinWait()
        }
    }

    private fun awaitFinishedOrBlocked(thread: Thread, lockOwner: Thread) {
        val threads = ManagementFactory.getThreadMXBean()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT)

        while (thread.isAlive) {
            val info = threads.getThreadInfo(thread.threadId())
            if (info != null && info.lockOwnerId == lockOwner.threadId()) return

            check(System.nanoTime() < deadline) {
                "${thread.name} neither finished nor waited for ${lockOwner.name}"
            }

            Thread.onSpinWait()
        }
    }

    private fun openEnabledDispatchers(vararg names: String): List<PluginDispatchers> {
        return names.map { name ->
            PluginDispatchers(name, scheduler).also { opened ->
                otherDispatchers += opened
                opened.enable()
            }
        }
    }

    private fun startPhase(owner: PluginDispatchers, name: String): Phase {
        val phase = Phase(owner, name)
        phases += phase
        phase.start()

        return phase
    }

    private fun startGlobalRegion(drainsContinuously: Boolean): GlobalRegion {
        val region = GlobalRegion(drainsContinuously)
        globalRegion = region
        scheduler.globalThread = region.thread
        region.thread.start()

        return region
    }

    private fun ranOnMain(owner: PluginDispatchers): Thread {
        return awaitResult(scope.async(owner.main) { Thread.currentThread() })
    }

    private fun <T> awaitResult(result: Deferred<T>): T {
        return runBlocking { withTimeout(TIMEOUT) { result.await() } }
    }

    private fun awaitQueued(count: Int) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT)

        while (scheduler.queued < count) {
            check(System.nanoTime() < deadline) {
                "only ${scheduler.queued} of $count tasks were scheduled"
            }
            Thread.onSpinWait()
        }
    }

    private fun fakeEntity(): Entity {
        val identity = Any()

        return Proxy.newProxyInstance(
            Entity::class.java.classLoader,
            arrayOf(Entity::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "hashCode" -> identity.hashCode()
                "equals" -> proxy === args?.get(0)
                "toString" -> "FakeEntity@${identity.hashCode()}"
                else -> null
            }
        } as Entity
    }

    /**
     * Runs a lifecycle phase of [owner] on a thread of its own and runs [hook]s in it until [end].
     *
     * With a [gate], the phase blocks its thread after it entered its loop until the gate opens,
     * so the loop runs nothing before.
     */
    private class Phase(
        private val owner: PluginDispatchers,
        name: String,
        private val gate: CountDownLatch? = null,
    ) {
        private val hooks = Channel<suspend () -> Unit>(Channel.UNLIMITED)
        private val entered = CountDownLatch(1)
        private val ended = CountDownLatch(1)

        val thread = Thread({ runPhase() }, name)

        @Volatile
        var failure: Throwable? = null
            private set

        val isEntered: Boolean get() = entered.count == 0L

        /**
         * Starts the phase thread without waiting until the phase entered its loop.
         */
        fun begin() {
            thread.start()
        }

        fun awaitEntered() {
            check(entered.await(TIMEOUT, TimeUnit.MILLISECONDS)) { "${thread.name} did not start" }
        }

        fun start() {
            begin()
            awaitEntered()
        }

        fun <T> hook(block: suspend () -> T): T {
            val result = CompletableDeferred<T>()
            val sent = hooks.trySend { result.completeWith(runCatching { block() }) }
            check(sent.isSuccess) { "${thread.name} has ended" }

            return runBlocking { withTimeout(TIMEOUT) { result.await() } }
        }

        fun end() {
            hooks.close()
            check(ended.await(TIMEOUT, TimeUnit.MILLISECONDS)) { "${thread.name} did not end" }
        }

        private fun runPhase() {
            try {
                runBlocking {
                    owner.lifecycle {
                        entered.countDown()
                        gate?.await(TIMEOUT, TimeUnit.MILLISECONDS)

                        for (hook in hooks) {
                            hook()
                        }
                    }
                }
            } catch (exception: Throwable) {
                failure = exception
            } finally {
                ended.countDown()
            }
        }
    }

    /**
     * A ticking global region thread that runs the scheduled tasks continuously or once per
     * [tick].
     */
    private inner class GlobalRegion(private val drainsContinuously: Boolean) {
        val thread = Thread({ tickUntilStopped() }, "global-region")

        @Volatile
        private var isRunning = true

        @Volatile
        private var hasPendingTick = false

        fun tick() {
            hasPendingTick = true
        }

        fun stop() {
            isRunning = false
            thread.join(TIMEOUT)
        }

        private fun tickUntilStopped() {
            while (isRunning) {
                if (drainsContinuously || hasPendingTick) {
                    hasPendingTick = false
                    scheduler.drain()
                }
                Thread.sleep(1)
            }
        }
    }

    /**
     * A read of the fake scheduler that blocks the reading thread until [release]: on [thread]
     * only, or on any thread if it is `null`.
     */
    private class PausedRead(val thread: Thread?) {
        private val reached = CountDownLatch(1)
        private val released = CountDownLatch(1)

        fun appliesToCurrentThread(): Boolean = thread == null || thread === Thread.currentThread()

        fun hold() {
            reached.countDown()
            released.await(TIMEOUT, TimeUnit.MILLISECONDS)
        }

        fun awaitReached() {
            check(reached.await(TIMEOUT, TimeUnit.MILLISECONDS)) {
                "${thread?.name ?: "no thread"} never reached the paused read"
            }
        }

        fun release() {
            released.countDown()
        }
    }

    /**
     * Records the thread a callback ran on.
     */
    private class CompletableThread {
        private val latch = CountDownLatch(1)

        @Volatile
        private var thread: Thread? = null

        fun record() {
            thread = Thread.currentThread()
            latch.countDown()
        }

        fun await(): Thread? {
            latch.await(TIMEOUT, TimeUnit.MILLISECONDS)

            return thread
        }
    }

    /**
     * Holds scheduled tasks until a test drains or retires them, like a server that ticks on
     * demand.
     */
    private class FakePaperTaskScheduler : PaperTaskScheduler {
        private val tasks = ConcurrentLinkedQueue<Scheduled>()

        val retiredBeforehand: MutableSet<Entity> = ConcurrentHashMap.newKeySet()

        @Volatile
        var globalThread: Thread? = null

        @Volatile
        var refuse = false

        @Volatile
        var retiringThread: Thread? = null

        val queued: Int get() = tasks.size

        @Volatile
        override var isRegionized = false

        private val pausedRead = AtomicReference<PausedRead?>()

        private val pausedAliveCheck = AtomicReference<PausedRead?>()

        private val pausedGlobalRun = AtomicReference<PausedRead?>()

        @Volatile
        private var isTicking = false

        override var isGlobalRegionTicking: Boolean
            get() {
                val paused = pausedRead.get()
                if (paused == null || !paused.appliesToCurrentThread()) return isTicking
                if (!pausedRead.compareAndSet(paused, null)) return isTicking

                paused.hold()

                return true
            }
            set(value) {
                isTicking = value
            }

        /**
         * Blocks the next read of [isGlobalRegionTicking] on [thread] until the returned read is
         * released; that read then returns `true`.
         */
        fun pauseTickingReadOn(thread: Thread): PausedRead {
            val paused = PausedRead(thread)
            pausedRead.set(paused)

            return paused
        }

        override fun isGlobalTickThread() = Thread.currentThread() === globalThread

        override fun isOwnedByCurrentRegion(
            world: World,
            chunkX: Int,
            chunkZ: Int,
        ) = isGlobalTickThread()

        override fun isOwnedByCurrentRegion(entity: Entity) = isGlobalTickThread()

        override fun isAlive(entity: Entity): Boolean {
            val paused = pausedAliveCheck.getAndSet(null)

            if (paused != null) {
                paused.hold()
            }

            return entity !in retiredBeforehand
        }

        /**
         * Blocks the next [isAlive] check, on any thread, until the returned read is released.
         */
        fun pauseNextAliveCheck(): PausedRead {
            val paused = PausedRead(thread = null)
            pausedAliveCheck.set(paused)

            return paused
        }

        /**
         * Blocks the next [runGlobal], on any thread, until the returned pause is released.
         */
        fun pauseNextGlobalRun(): PausedRead {
            val paused = PausedRead(thread = null)
            pausedGlobalRun.set(paused)

            return paused
        }

        override fun runGlobal(task: Runnable) {
            val paused = pausedGlobalRun.getAndSet(null)

            if (paused != null) {
                paused.hold()
            }

            schedule(Scheduled(task, null, null))
        }

        override fun runRegion(world: World, chunkX: Int, chunkZ: Int, task: Runnable) = schedule(
            Scheduled(task, null, null),
        )

        override fun runEntity(entity: Entity, task: Runnable, retired: Runnable): Boolean {
            if (entity in retiredBeforehand) return false

            schedule(Scheduled(task, retired, entity))

            return true
        }

        override fun runGlobalDelayed(task: Runnable, delayTicks: Long): DelayedTask {
            throw UnsupportedOperationException()
        }

        override fun runRegionDelayed(
            world: World,
            chunkX: Int,
            chunkZ: Int,
            task: Runnable,
            delayTicks: Long,
        ): DelayedTask {
            throw UnsupportedOperationException()
        }

        override fun runEntityDelayed(
            entity: Entity,
            task: Runnable,
            retired: Runnable,
            delayTicks: Long,
        ): DelayedTask? {
            throw UnsupportedOperationException()
        }

        fun drain() {
            while (true) tasks.poll()?.task?.run() ?: return
        }

        fun retire(entity: Entity) {
            retiringThread = Thread.currentThread()
            val entityTasks = tasks.filter { it.entity == entity }
            for (scheduled in entityTasks) {
                if (tasks.remove(scheduled)) scheduled.retired?.run()
            }
        }

        private fun schedule(scheduled: Scheduled) {
            if (refuse) throw IllegalStateException(
                "Plugin attempted to register task while disabled",
            )
            tasks += scheduled
        }

        private class Scheduled(val task: Runnable, val retired: Runnable?, val entity: Entity?)
    }

    private companion object {
        const val TIMEOUT = 5_000L
        const val RACE_ROUNDS = 200

        /**
         * How long a phase pumps its loop to show that a block does not reach it, in milliseconds.
         */
        const val PUMP_TIME = 200L

        /**
         * How long a test waits for work that must not need a stuck phase, in milliseconds; shorter
         * than [TIMEOUT], after which a gated phase stops blocking.
         */
        const val RECOVERY_TIME = 1_000L
    }
}
