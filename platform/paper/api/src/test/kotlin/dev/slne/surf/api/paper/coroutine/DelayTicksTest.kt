package dev.slne.surf.api.paper.coroutine

import kotlinx.coroutines.*
import org.bukkit.World
import org.bukkit.entity.Entity
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class DelayTicksTest {

    private val scheduler = TickingScheduler()
    private val dispatchers = PluginDispatchers("test", scheduler)
    private val scope = CoroutineScope(SupervisorJob() + CoroutineExceptionHandler { _, _ -> })

    @BeforeEach
    fun standOnTheGlobalThread() {
        scheduler.globalThread = Thread.currentThread()
    }

    @AfterEach
    fun close() {
        scope.cancel()
        dispatchers.close()
    }

    @Test
    fun `a tick is 50 milliseconds`() {
        assertEquals(0.milliseconds, 0.ticks)
        assertEquals(50.milliseconds, 1.ticks)
        assertEquals(150.milliseconds, 3.ticks)
        assertEquals(1_000.milliseconds, 20.ticks)
    }

    @Test
    fun `main waits n ticks of the global scheduler`() {
        dispatchers.enable()
        val job = launchWaiting(dispatchers.main, ticks = 3)

        assertEquals(listOf("global"), scheduler.scheduledOn)
        scheduler.tick(2)
        assertFalse(job.isCompleted)

        scheduler.tick()
        assertTrue(job.isCompleted)
        assertFalse(job.isCancelled)
    }

    @Test
    fun `a region waits n ticks of the region scheduler`() {
        dispatchers.enable()
        val job = launchWaiting(dispatchers.region(fakeWorld(), 4, 5), ticks = 2)

        assertEquals(listOf("region"), scheduler.scheduledOn)
        scheduler.tick(1)
        assertFalse(job.isCompleted)

        scheduler.tick()
        assertTrue(job.isCompleted)
    }

    @Test
    fun `an entity waits n ticks of its own scheduler`() {
        dispatchers.enable()
        val job = launchWaiting(dispatchers.entity(fakeEntity()), ticks = 4)

        assertEquals(listOf("entity"), scheduler.scheduledOn)
        scheduler.tick(3)
        assertFalse(job.isCompleted)

        scheduler.tick()
        assertTrue(job.isCompleted)
    }

    @Test
    fun `a coroutine on another dispatcher waits on the global scheduler`() {
        dispatchers.enable()
        val context = Dispatchers.Default + PaperDispatchersElement(dispatchers)
        val job = launchWaiting(context, ticks = 2)
        awaitScheduled(1)

        assertEquals(listOf("global"), scheduler.scheduledOn)
        scheduler.tick(1)
        assertFalse(job.isCompleted)

        scheduler.tick()
        joinWithTimeout(job)
        assertFalse(job.isCancelled)
    }

    @Test
    fun `a coroutine without a surf plugin cannot wait for ticks`() {
        val job = scope.launch(Dispatchers.Default) { delayTicks(1) }

        joinWithTimeout(job)

        assertTrue(job.isCancelled)
        assertTrue(scheduler.scheduledOn.isEmpty())
    }

    @Test
    fun `waiting for no tick returns at once and a negative count fails`() {
        dispatchers.enable()
        val zero = launchWaiting(dispatchers.main, ticks = 0)
        val negative = scope.launch(dispatchers.main) { delayTicks(-1) }

        assertTrue(zero.isCompleted)
        assertFalse(zero.isCancelled)
        assertTrue(negative.isCancelled)
        assertTrue(scheduler.scheduledOn.isEmpty())
    }

    @Test
    fun `a wait before the plugin enables starts when it enables`() {
        val job = launchWaiting(dispatchers.main, ticks = 2)

        scheduler.tick(5)
        assertFalse(job.isCompleted)
        assertTrue(scheduler.scheduledOn.isEmpty())

        dispatchers.enable()
        scheduler.tick(1)
        assertFalse(job.isCompleted)

        scheduler.tick()
        assertTrue(job.isCompleted)
        assertFalse(job.isCancelled)
    }

    @Test
    fun `disabling the plugin cancels a wait Paper would silently drop`() {
        dispatchers.enable()
        val job = launchWaiting(dispatchers.main, ticks = 5)

        dispatchers.beginDisable()
        joinWithTimeout(job)

        assertTrue(job.isCancelled)
        assertTrue(scheduler.isCancelled(0))
    }

    @Test
    fun `a wait after the plugin disabled is cancelled`() {
        dispatchers.enable()
        dispatchers.beginDisable()

        val job = launchWaiting(dispatchers.main, ticks = 1)
        joinWithTimeout(job)

        assertTrue(job.isCancelled)
        assertTrue(scheduler.scheduledOn.isEmpty())
    }

    @Test
    fun `a removed entity cancels its wait`() {
        dispatchers.enable()
        val entity = fakeEntity()
        val job = launchWaiting(dispatchers.entity(entity), ticks = 3)

        scheduler.retire(entity)
        joinWithTimeout(job)

        assertTrue(job.isCancelled)
    }

    @Test
    fun `an entity that is already removed cancels the wait`() {
        dispatchers.enable()
        val entity = fakeEntity()
        scheduler.retiredOnSchedule += entity

        val job = launchWaiting(dispatchers.entity(entity), ticks = 2)
        joinWithTimeout(job)

        assertTrue(job.isCancelled)
    }

    @Test
    fun `cancelling the waiting coroutine cancels the scheduled task`() {
        dispatchers.enable()
        val job = launchWaiting(dispatchers.main, ticks = 3)

        job.cancel()

        assertTrue(scheduler.isCancelled(0))
        scheduler.tick(3)
        assertTrue(job.isCancelled)
    }

    @Test
    fun `a scheduler that refuses the task cancels the wait`() {
        dispatchers.enable()
        scheduler.refuse = true

        val job = launchWaiting(dispatchers.main, ticks = 1)
        joinWithTimeout(job)

        assertTrue(job.isCancelled)
    }

    private fun launchWaiting(context: CoroutineContext, ticks: Int): Job {
        return scope.launch(context) { delayTicks(ticks) }
    }

    private fun awaitScheduled(count: Int) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT)

        while (scheduler.scheduledOn.size < count) {
            check(System.nanoTime() < deadline) { "no task was scheduled" }
            Thread.onSpinWait()
        }
    }

    private fun joinWithTimeout(job: Job) {
        runBlocking {
            withTimeout(TIMEOUT) { job.join() }
        }
    }

    private fun fakeWorld(): World = fake()

    private fun fakeEntity(): Entity = fake()

    private inline fun <reified T : Any> fake(): T {
        val identity = Any()

        return Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "hashCode" -> identity.hashCode()
                "equals" -> proxy === args?.get(0)
                "toString" -> "Fake${T::class.simpleName}@${identity.hashCode()}"
                else -> null
            }
        } as T
    }

    /**
     * Counts ticks on demand and runs a delayed task on the tick it is due, like a server.
     */
    private class TickingScheduler : PaperTaskScheduler {
        private val delayed = CopyOnWriteArrayList<Delayed>()
        private val all = CopyOnWriteArrayList<Delayed>()

        val scheduledOn = CopyOnWriteArrayList<String>()
        val retiredOnSchedule: MutableSet<Entity> = ConcurrentHashMap.newKeySet()

        @Volatile
        var globalThread: Thread? = null

        @Volatile
        var refuse = false

        @Volatile
        private var now = 0L

        override val isRegionized = false

        override val isGlobalRegionTicking = true

        override fun isGlobalTickThread(): Boolean = Thread.currentThread() === globalThread

        override fun isOwnedByCurrentRegion(world: World, chunkX: Int, chunkZ: Int): Boolean {
            return isGlobalTickThread()
        }

        override fun isOwnedByCurrentRegion(entity: Entity): Boolean = isGlobalTickThread()

        override fun isAlive(entity: Entity): Boolean = true

        override fun runGlobal(task: Runnable) {
            error("not used")
        }

        override fun runRegion(world: World, chunkX: Int, chunkZ: Int, task: Runnable) {
            error("not used")
        }

        override fun runEntity(entity: Entity, task: Runnable, retired: Runnable): Boolean {
            error("not used")
        }

        override fun runGlobalDelayed(task: Runnable, delayTicks: Long): DelayedTask {
            return schedule(kind = "global", task = task, delayTicks = delayTicks)
        }

        override fun runRegionDelayed(
            world: World,
            chunkX: Int,
            chunkZ: Int,
            task: Runnable,
            delayTicks: Long,
        ): DelayedTask {
            return schedule(kind = "region", task = task, delayTicks = delayTicks)
        }

        override fun runEntityDelayed(
            entity: Entity,
            task: Runnable,
            retired: Runnable,
            delayTicks: Long,
        ): DelayedTask? {
            if (entity in retiredOnSchedule) return null

            return schedule(
                kind = "entity",
                task = task,
                retired = retired,
                entity = entity,
                delayTicks = delayTicks,
            )
        }

        fun tick(count: Int = 1) {
            repeat(count) {
                now++

                for (task in delayed.toList()) {
                    if (task.due <= now && !task.isCancelled && delayed.remove(task)) {
                        task.task.run()
                    }
                }
            }
        }

        fun retire(entity: Entity) {
            for (task in delayed.filter { scheduled -> scheduled.entity == entity }) {
                if (delayed.remove(task)) {
                    task.retired?.run()
                }
            }
        }

        fun isCancelled(index: Int): Boolean = all[index].isCancelled

        private fun schedule(
            kind: String,
            task: Runnable,
            retired: Runnable? = null,
            entity: Entity? = null,
            delayTicks: Long,
        ): DelayedTask {
            check(!refuse) { "Plugin attempted to register task while disabled" }
            require(delayTicks >= 1) { "Delay ticks may not be <= 0" }

            scheduledOn += kind
            val scheduled = Delayed(
                due = now + delayTicks,
                task = task,
                retired = retired,
                entity = entity,
            )
            delayed += scheduled
            all += scheduled

            return DelayedTask { scheduled.isCancelled = true }
        }

        private class Delayed(
            val due: Long,
            val task: Runnable,
            val retired: Runnable?,
            val entity: Entity?,
        ) {
            @Volatile
            var isCancelled = false
        }
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
