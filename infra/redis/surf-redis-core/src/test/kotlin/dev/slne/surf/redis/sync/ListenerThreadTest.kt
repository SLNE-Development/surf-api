package dev.slne.surf.redis.sync

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.commitWithoutEvent
import dev.slne.surf.redis.repro.rawSet
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.set.SyncSetChange
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Test
import org.redisson.client.codec.StringCodec
import java.util.concurrent.BlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.*

/**
 * Verifies the thread that invokes a listener and what Redis holds at that moment, as
 * [SyncStructure.addListener] and the README promise them.
 *
 * `SyncListenerContractTest` covers the thread of a change that another node made.
 */
class ListenerThreadTest {

    @Test
    fun `a mutation notifies on the calling thread before its write is sent`() {
        withSet {
            val callingThread = Thread.currentThread()
            val deliveries = recordAdditions(::isStoredAfterSendWindow)

            assertTrue(set.add(FIRST))
            runBlocking { assertTrue(set.addAndAwait(SECOND)) }

            for (element in listOf(FIRST, SECOND)) {
                val delivery = deliveries.next()
                assertEquals(expected = element, actual = delivery.element)
                assertSame(callingThread, delivery.thread)
                assertFalse(delivery.observation, "Redis stored $element before the listener ran")
            }
        }
    }

    @Test
    fun `a Remote mutation notifies on the resuming thread after Redis committed it`() {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
            withSet {
                val resumingThread = runBlocking(dispatcher) { Thread.currentThread() }
                val deliveries = recordAdditions(::isStored)

                runBlocking { withContext(dispatcher) { assertTrue(set.addRemote(FIRST)) } }

                val delivery = deliveries.next()
                assertSame(resumingThread, delivery.thread)
                assertTrue(delivery.observation, "the listener ran before Redis stored the element")
            }
        }
    }

    @Test
    fun `a resync notifies on a Redisson thread`() {
        withSet {
            val deliveries = recordAdditions {}
            observer.commitWithoutEvent(versionKey) {
                redisson.getSet<String>(dataKey, StringCodec.INSTANCE).add(FIRST.toString())
            }

            runBlocking { set.snapshotRemote() }

            val delivery = deliveries.next()
            assertEquals(expected = FIRST, actual = delivery.element)
            assertNotSame(Thread.currentThread(), delivery.thread)
            assertTrue(delivery.thread.name.startsWith("redisson-"), delivery.thread.name)
            assertTrue(delivery.thread.isVirtual, delivery.thread.name)
        }
    }

    private fun withSet(test: SetNode.() -> Unit) {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("listener-thread")
            lateinit var set: SyncSet<Int>
            nodes.connect("node-a") { set = createSyncSet(id) }
            val observer = nodes.connect("observer") {}

            SetNode(observer, set, id).test()
        }
    }

    private fun <T> BlockingQueue<Delivery<T>>.next(): Delivery<T> {
        val delivery = poll(10, TimeUnit.SECONDS)

        return assertNotNull(delivery, "no change was delivered within 10 seconds")
    }

    /**
     * An element that a listener was told about, the thread that told it, and what the listener
     * observed then.
     */
    private class Delivery<T>(val element: Int, val thread: Thread, val observation: T)

    /**
     * A [set] of node a, and an [observer] that reads and changes Redis directly.
     */
    private class SetNode(val observer: RedisApi, val set: SyncSet<Int>, id: String) {
        val dataKey = "surf-redis:sync:set:$id:snapshot"
        val versionKey = "surf-redis:sync:set:$id:version"

        /**
         * Registers a listener that records every added element with what [observe] returns for it.
         */
        fun <T> recordAdditions(observe: (element: Int) -> T): BlockingQueue<Delivery<T>> {
            val deliveries = LinkedBlockingQueue<Delivery<T>>()
            set.addListener { change ->
                if (change is SyncSetChange.Added) {
                    val observation = observe(change.element)
                    deliveries += Delivery(change.element, Thread.currentThread(), observation)
                }
            }

            return deliveries
        }

        fun isStored(element: Int): Boolean = element.toString() in observer.rawSet(dataKey)

        /**
         * Returns [isStored] after a pause in which a write that was already sent would reach
         * Redis.
         */
        fun isStoredAfterSendWindow(element: Int): Boolean {
            Thread.sleep(SEND_WINDOW_MILLIS)

            return isStored(element)
        }
    }

    private companion object {
        const val FIRST = 1
        const val SECOND = 2
        const val SEND_WINDOW_MILLIS = 200L
    }
}
