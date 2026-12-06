package dev.slne.surf.api.paper.coroutine

import kotlinx.coroutines.Dispatchers
import org.jetbrains.lincheck.datastructures.ModelCheckingOptions
import org.jetbrains.lincheck.datastructures.Operation
import org.jetbrains.lincheck.datastructures.StressOptions
import org.jetbrains.lincheck.datastructures.Validate
import org.junit.jupiter.api.Tag
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.test.Test

/**
 * Verifies that entering, retiring and selecting lifecycle loops is linearizable.
 *
 * The operations mirror real usage: a loop enters once, and retires only after it entered, possibly
 * more than once. Each loop's own lifecycle is serialized by its lock, while different loops enter,
 * retire and are selected concurrently. Loops 0 and 2 belong to owner X, loop 1 to owner Y. Loop 1
 * always stands in for the main thread and runs regions and entities. Loop 2 stands in until a
 * selection finds the global region ticking, and never again afterwards; [startTicking] and
 * [stopTicking] change the ticking state at any time and return the previous one, which orders
 * them in every history. A selection returns the pool index of the selected loop, or -1. A loop
 * that reads as ended is never selected afterwards.
 */
@Tag("lincheck")
class LifecycleLoopsLincheckTest {
    private val ownerX = Any()
    private val ownerY = Any()
    private val registry = LifecycleLoops()
    private val isTicking = AtomicBoolean()

    private val pool = listOf(
        loop(ownerX, isStandingIn = { false }, runsRegionsAndEntities = false),
        loop(ownerY, isStandingIn = { true }, runsRegionsAndEntities = true),
        loop(ownerX, isStandingIn = { !isTicking.get() }, runsRegionsAndEntities = false),
    )
    private val lifecycles = List(pool.size) { Lifecycle() }

    @Operation
    fun enter0(): Boolean = enter(0)

    @Operation
    fun enter1(): Boolean = enter(1)

    @Operation
    fun enter2(): Boolean = enter(2)

    @Operation
    fun retire0(): Boolean = retire(0)

    @Operation
    fun retire1(): Boolean = retire(1)

    @Operation
    fun retire2(): Boolean = retire(2)

    @Operation
    fun mainLoopForX(): Int = indexOf(registry.mainLoopFor(ownerX))

    @Operation
    fun mainLoopForY(): Int = indexOf(registry.mainLoopFor(ownerY))

    @Operation
    fun regionLoop(): Int = indexOf(registry.regionLoop())

    @Operation
    fun startTicking(): Boolean = isTicking.getAndSet(true)

    @Operation
    fun stopTicking(): Boolean = isTicking.getAndSet(false)

    @Operation
    fun endedLoopsAreNeverSelected(): Boolean {
        val ended = pool.filter { loop -> loop.isEnded }
        val selected = listOf(
            registry.mainLoopFor(ownerX),
            registry.mainLoopFor(ownerY),
            registry.regionLoop(),
        )

        return selected.none { loop -> ended.any { endedLoop -> endedLoop === loop } }
    }

    @Validate
    fun validate() {
        val registered = (registry.ownedBy(ownerX) + registry.ownedBy(ownerY))
            .map(::indexOf)
            .toSet()
        val live = pool.indices
            .filter { index -> lifecycles[index].hasEntered && !lifecycles[index].hasRetired }
            .toSet()

        check(registered == live) { "registry holds loops $registered, expected $live" }
        check(registered.none { index -> pool[index].isEnded }) {
            "registry holds an ended loop: $registered"
        }
    }

    @Test
    fun stressTesting() {
        StressOptions()
            .iterations(30)
            .threads(3)
            .actorsPerThread(3)
            .invocationsPerIteration(1_000)
            .check(this::class)
    }

    @Test
    fun modelChecking() {
        ModelCheckingOptions()
            .iterations(10)
            .threads(2)
            .actorsPerThread(3)
            .invocationsPerIteration(500)
            .check(this::class)
    }

    /**
     * A selection that reads the registry before a loop of its owner enters, and the stand-in
     * status after the global region started ticking, must not return -1.
     */
    @Test
    fun selectionAcrossEntryAndFirstTick() {
        ModelCheckingOptions()
            .iterations(0)
            .addCustomScenario {
                parallel {
                    thread {
                        actor(LifecycleLoopsLincheckTest::enter2)
                        actor(LifecycleLoopsLincheckTest::mainLoopForY)
                    }
                    thread {
                        actor(LifecycleLoopsLincheckTest::enter1)
                        actor(LifecycleLoopsLincheckTest::startTicking)
                    }
                }
            }
            .check(this::class)
    }

    /**
     * A selection that finds loop 2 standing in must not overtake a concurrent selection that
     * already found it not standing in and has yet to latch that.
     */
    @Test
    fun selectionsRacingTheStandInLatch() {
        ModelCheckingOptions()
            .iterations(0)
            .addCustomScenario {
                initial {
                    actor(LifecycleLoopsLincheckTest::enter2)
                }
                parallel {
                    thread {
                        actor(LifecycleLoopsLincheckTest::startTicking)
                        actor(LifecycleLoopsLincheckTest::mainLoopForY)
                    }
                    thread {
                        actor(LifecycleLoopsLincheckTest::stopTicking)
                        actor(LifecycleLoopsLincheckTest::mainLoopForY)
                    }
                }
            }
            .check(this::class)
    }

    private fun enter(index: Int): Boolean {
        val lifecycle = lifecycles[index]

        return lifecycle.lock.withLock {
            if (lifecycle.hasEntered) return false

            lifecycle.hasEntered = true
            registry.enter(pool[index])
            true
        }
    }

    private fun retire(index: Int): Boolean {
        val lifecycle = lifecycles[index]

        return lifecycle.lock.withLock {
            if (!lifecycle.hasEntered) return false

            lifecycle.hasRetired = true
            registry.retire(pool[index])
            true
        }
    }

    private fun indexOf(loop: LifecycleLoop?): Int {
        return pool.indexOfFirst { candidate -> candidate === loop }
    }

    private fun loop(
        owner: Any,
        isStandingIn: () -> Boolean,
        runsRegionsAndEntities: Boolean,
    ): LifecycleLoop {
        return LifecycleLoop(
            owner = owner,
            dispatcher = Dispatchers.Unconfined,
            thread = Thread.currentThread(),
            isStandingIn = isStandingIn,
            runsRegionsAndEntities = runsRegionsAndEntities,
        )
    }

    /**
     * The test's record of one pool loop, serialized by [lock] as its phase serializes it.
     */
    private class Lifecycle {
        val lock = ReentrantLock()

        @Volatile
        var hasEntered = false

        @Volatile
        var hasRetired = false
    }
}
