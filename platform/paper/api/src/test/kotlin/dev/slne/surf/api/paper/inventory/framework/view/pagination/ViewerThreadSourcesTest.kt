package dev.slne.surf.api.paper.inventory.framework.view.pagination

import dev.slne.surf.api.inventory.framework.internal.ViewerThreadPages
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ViewerThreadSourcesTest {

    private val dispatchers = FakeDispatchers()
    private val owner = Any()
    private val player = fakePlayer()

    @AfterEach
    fun close() {
        ViewerThreadPages.cancel(owner)
        dispatchers.close()
    }

    @Test
    fun `a page that completes off the viewer thread is delivered on the entity dispatcher`() {
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliverOnThreadOf(dispatchers, owner, player, source)
        val renderThread = delivered.thenApply { Thread.currentThread().name.substringBefore(" @") }

        CompletableFuture.runAsync { source.complete(listOf("a")) }.join()

        assertEquals(VIEWER_THREAD, renderThread.get(TIMEOUT, TimeUnit.SECONDS))
    }

    @Test
    fun `a source that is already complete is delivered on the entity dispatcher`() {
        val gate = dispatchers.hold()
        val source = CompletableFuture.completedFuture<Iterable<String>>(listOf("a"))
        val delivered = deliverOnThreadOf(dispatchers, owner, player, source)
        val renderThread = delivered.thenApply { Thread.currentThread().name.substringBefore(" @") }

        gate.countDown()

        assertEquals(VIEWER_THREAD, renderThread.get(TIMEOUT, TimeUnit.SECONDS))
    }

    @Test
    fun `a page that completes on the viewer thread is delivered in place`() {
        val isDeliveredInPlace = dispatchers.onViewerThread {
            val source = CompletableFuture.completedFuture<Iterable<String>>(listOf("a"))

            deliverOnThreadOf(dispatchers, owner, player, source).isDone
        }

        assertTrue(isDeliveredInPlace)
    }

    @Test
    fun `a failed source delivers an empty page on the entity dispatcher`() {
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliverOnThreadOf(dispatchers, owner, player, source)
        val renderThread = delivered.thenApply { Thread.currentThread().name.substringBefore(" @") }

        CompletableFuture.runAsync { source.completeExceptionally(IllegalStateException("boom")) }
            .join()

        assertEquals(VIEWER_THREAD, renderThread.get(TIMEOUT, TimeUnit.SECONDS))
        assertEquals(emptyList(), delivered.get().toList())
    }

    @Test
    fun `no page is delivered when the dispatcher rejects the hand-over`() {
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliverOnThreadOf(dispatchers, owner, player, source)

        dispatchers.isEntityRemoved = true
        source.complete(listOf("a"))

        assertTrue(dispatchers.rejectedBlockFinished.await(TIMEOUT, TimeUnit.SECONDS))
        assertFalse(delivered.isDone)
    }

    @Test
    fun `no page is delivered without a viewer`() {
        val source = CompletableFuture.completedFuture<Iterable<String>>(listOf("a"))
        val delivered = deliverOnThreadOf(dispatchers, owner, null, source)

        dispatchers.drain()

        assertFalse(delivered.isDone)
    }

    private fun fakePlayer(): Player {
        return Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { proxy, method, arguments ->
            when (method.name) {
                "isOnline" -> true
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === arguments[0]
                "toString" -> "FakePlayer"
                else -> throw UnsupportedOperationException(method.name)
            }
        } as Player
    }

    /**
     * Dispatchers whose entity dispatcher runs on one named thread, and rejects like Paper does
     * for a removed entity: it cancels the coroutine and finishes the block elsewhere.
     */
    private class FakeDispatchers : PaperDispatchers {

        private val executor = Executors.newSingleThreadExecutor { task ->
            Thread(task, VIEWER_THREAD)
        }

        @Volatile
        var isEntityRemoved = false

        val rejectedBlockFinished = CountDownLatch(1)

        override val main: CoroutineDispatcher get() = error("unused")
        override val async: CoroutineDispatcher get() = Dispatchers.Default

        override fun region(world: World, chunkX: Int, chunkZ: Int): CoroutineDispatcher {
            error("unused")
        }

        override fun region(location: Location): CoroutineDispatcher = error("unused")

        override fun entity(entity: Entity): CoroutineDispatcher = EntityDispatcher()

        fun <T> onViewerThread(action: () -> T): T {
            return executor.submit<T> { action() }.get(TIMEOUT, TimeUnit.SECONDS)
        }

        fun hold(): CountDownLatch {
            val gate = CountDownLatch(1)
            executor.execute { gate.await() }

            return gate
        }

        fun drain() {
            executor.submit { }.get(TIMEOUT, TimeUnit.SECONDS)
        }

        fun close() {
            executor.shutdownNow()
        }

        private inner class EntityDispatcher : CoroutineDispatcher() {

            override fun isDispatchNeeded(context: CoroutineContext): Boolean {
                return !Thread.currentThread().name.startsWith(VIEWER_THREAD)
            }

            override fun dispatch(context: CoroutineContext, block: Runnable) {
                if (isEntityRemoved) {
                    context.cancel(CancellationException("The entity was removed"))
                    Dispatchers.IO.dispatch(Dispatchers.IO) {
                        block.run()
                        rejectedBlockFinished.countDown()
                    }

                    return
                }

                executor.execute(block)
            }
        }
    }

    private companion object {
        const val VIEWER_THREAD = "viewer-thread"
        const val TIMEOUT = 10L
    }
}
