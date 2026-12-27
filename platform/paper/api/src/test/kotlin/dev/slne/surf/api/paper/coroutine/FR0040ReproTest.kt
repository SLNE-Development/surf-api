package dev.slne.surf.api.paper.coroutine

import kotlinx.coroutines.*
import org.bukkit.World
import org.bukkit.entity.Entity
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.lang.Runnable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * Guards FR-0040: while the global region ticks, a lifecycle phase on another thread never runs
 * another plugin's main work, and once every phase ended, main work reaches the server again,
 * whatever order the phases ended in.
 */
class FR0040ReproTest {

    private val scheduler = RecordingScheduler()
    private val disabling = PluginDispatchers("disabling", scheduler)
    private val bystander = PluginDispatchers("bystander", scheduler)
    private val scope = CoroutineScope(SupervisorJob())

    @AfterEach
    fun cleanUp() {
        scope.cancel()
        disabling.close()
        bystander.close()
        scheduler.stopTicking()
    }

    @Test
    fun `main work of another plugin runs on the ticking global thread during a lifecycle phase`() {
        scheduler.isRegionized = true
        scheduler.startTicking()
        disabling.enable()
        bystander.enable()

        val ranOn = runBlocking {
            disabling.lifecycle {
                disabling.beginDisable()

                withTimeout(TIMEOUT) {
                    withContext(Dispatchers.Default) {
                        withContext(bystander.main) { Thread.currentThread() }
                    }
                }
            }
        }

        assertSame(
            scheduler.globalThread,
            ranOn,
            "main work of another plugin ran on '${ranOn.name}', the thread of the lifecycle " +
                "phase, instead of the ticking global region thread",
        )
    }

    @Test
    fun `main work is not lost after phases on two threads end in start order`() {
        scheduler.isRegionized = true
        bystander.enable()
        val first = Phase("first")
        val second = Phase("second")

        first.start()
        second.start()
        first.end()
        second.end()
        scheduler.startTicking()

        val job = scope.launch(bystander.main) { }
        val finished = runBlocking { withTimeoutOrNull(LOST_WORK_TIMEOUT) { job.join() } }

        assertNotNull(
            finished,
            "main work dispatched after both phases ended neither ran nor was rejected",
        )
    }

    /**
     * Runs a lifecycle phase on a thread of its own until [end] releases it.
     */
    private inner class Phase(name: String) {
        private val entered = CountDownLatch(1)
        private val release = CompletableDeferred<Unit>()
        private val thread = Thread(
            {
                runBlocking {
                    disabling.lifecycle {
                        entered.countDown()
                        release.await()
                    }
                }
            },
            name,
        )

        fun start() {
            thread.start()
            check(entered.await(TIMEOUT, TimeUnit.MILLISECONDS)) { "phase did not start" }
        }

        fun end() {
            release.complete(Unit)
            thread.join(TIMEOUT)
        }
    }

    /**
     * Queues scheduled tasks and runs them on a global region thread that ticks on request.
     */
    private class RecordingScheduler : PaperTaskScheduler {
        private val tasks = ConcurrentLinkedQueue<Runnable>()

        @Volatile
        var globalThread: Thread? = null
            private set

        @Volatile
        private var ticking = false

        @Volatile
        override var isRegionized = false

        override val isGlobalRegionTicking: Boolean
            get() = ticking

        fun startTicking() {
            ticking = true
            globalThread = Thread(
                {
                    while (ticking) {
                        tasks.poll()?.run() ?: Thread.sleep(1)
                    }
                },
                "global-region",
            ).apply {
                isDaemon = true
                start()
            }
        }

        fun stopTicking() {
            ticking = false
        }

        override fun isGlobalTickThread(): Boolean = Thread.currentThread() === globalThread

        override fun isOwnedByCurrentRegion(world: World, chunkX: Int, chunkZ: Int): Boolean {
            return isGlobalTickThread()
        }

        override fun isOwnedByCurrentRegion(entity: Entity): Boolean = isGlobalTickThread()

        override fun isAlive(entity: Entity): Boolean = true

        override fun runGlobal(task: Runnable) {
            tasks += task
        }

        override fun runRegion(world: World, chunkX: Int, chunkZ: Int, task: Runnable) {
            tasks += task
        }

        override fun runEntity(entity: Entity, task: Runnable, retired: Runnable): Boolean {
            tasks += task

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
    }

    private companion object {
        const val TIMEOUT = 5_000L
        const val LOST_WORK_TIMEOUT = 2_000L
    }
}
