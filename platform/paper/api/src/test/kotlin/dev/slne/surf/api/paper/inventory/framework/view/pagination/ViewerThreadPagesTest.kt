package dev.slne.surf.api.paper.inventory.framework.view.pagination

import dev.slne.surf.api.inventory.framework.internal.ViewerThread
import dev.slne.surf.api.inventory.framework.internal.ViewerThreadPages
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.*
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ViewerThreadPagesTest {

    private val viewer = FakeViewerThread()
    private val owner = Any()
    private val failures = ConcurrentLinkedQueue<Throwable>()

    @AfterEach
    fun close() {
        ViewerThreadPages.cancel(owner)
        viewer.close()
    }

    @Test
    fun `a page that completes on another thread is delivered on the viewer thread`() {
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliver(source)
        val renderThread = delivered.thenApply { Thread.currentThread().name }

        CompletableFuture.runAsync { source.complete(listOf("a", "b")) }.join()

        assertEquals(VIEWER_THREAD, renderThread.get(TIMEOUT, TimeUnit.SECONDS))
        assertEquals(listOf("a", "b"), delivered.get().toList())
    }

    @Test
    fun `a page that is already complete is still delivered on the viewer thread`() {
        val gate = viewer.hold()
        val source = CompletableFuture.completedFuture<Iterable<String>>(listOf("a"))
        val delivered = deliver(source)
        val renderThread = delivered.thenApply { Thread.currentThread().name }

        gate.countDown()

        assertEquals(VIEWER_THREAD, renderThread.get(TIMEOUT, TimeUnit.SECONDS))
    }

    @Test
    fun `a failed source shows an empty page and reports the failure once`() {
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliver(source)
        val renderThread = delivered.thenApply { Thread.currentThread().name }
        val failure = IllegalStateException("boom")

        CompletableFuture.runAsync { source.completeExceptionally(failure) }.join()

        assertEquals(VIEWER_THREAD, renderThread.get(TIMEOUT, TimeUnit.SECONDS))
        assertEquals(emptyList(), delivered.get().toList())
        assertEquals(1, failures.size)
        assertTrue(failures.single().hasCause(failure))
    }

    @Test
    fun `a source cancelled by its own scope shows an empty page and reports it`() {
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliver(source)

        source.cancel(true)

        assertEquals(emptyList(), delivered.get(TIMEOUT, TimeUnit.SECONDS).toList())
        assertEquals(1, failures.size)
    }

    @Test
    fun `no page is delivered once the viewer is gone`() {
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliver(source)

        viewer.isOnline = false
        source.complete(listOf("a"))
        viewer.drain()

        assertFalse(delivered.isDone)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `no failure is reported once the viewer is gone`() {
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliver(source)

        viewer.isOnline = false
        source.completeExceptionally(IllegalStateException("boom"))
        viewer.drain()

        assertFalse(delivered.isDone)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `cancelling the owner cancels the loading and drops the page`() {
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliver(source)

        ViewerThreadPages.cancel(owner)
        viewer.drain()

        assertTrue(source.isCancelled)
        assertFalse(delivered.isDone)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `cancelling the owner between completion and hand-over drops the page`() {
        val gate = viewer.hold()
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliver(source)

        source.complete(listOf("a"))
        ViewerThreadPages.cancel(owner)
        gate.countDown()
        viewer.drain()

        assertFalse(delivered.isDone)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `a delivered page leaves no pending source behind`() {
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliver(source)

        source.complete(listOf("a"))
        delivered.get(TIMEOUT, TimeUnit.SECONDS)
        viewer.drain()

        assertEquals(0, pendingSourceCount(owner))
    }

    @Test
    fun `a page dropped between completion and hand-over leaves no pending source behind`() {
        val gate = viewer.hold()
        val source = CompletableFuture<Iterable<String>>()
        deliver(source)

        source.complete(listOf("a"))
        ViewerThreadPages.cancel(owner)
        gate.countDown()
        viewer.drain()

        assertEquals(0, pendingSourceCount(owner))
    }

    @Test
    fun `a page for a viewer that is gone leaves no pending source behind`() {
        val source = CompletableFuture<Iterable<String>>()
        deliver(source)

        viewer.isOnline = false
        source.complete(listOf("a"))
        viewer.drain()

        assertEquals(0, pendingSourceCount(owner))
    }

    @Test
    fun `cancelling an owner leaves the sources of another owner alone`() {
        val other = Any()
        val source = CompletableFuture<Iterable<String>>()
        val delivered = ViewerThreadPages.deliver(other, source, viewer) { failure ->
            failures += failure
        }

        ViewerThreadPages.cancel(owner)
        source.complete(listOf("a"))

        assertEquals(listOf("a"), delivered.get(TIMEOUT, TimeUnit.SECONDS).toList())

        ViewerThreadPages.cancel(other)
    }

    private fun deliver(
        source: CompletableFuture<Iterable<String>>,
    ): CompletableFuture<Iterable<String>> {
        return ViewerThreadPages.deliver(owner, source, viewer) { failure -> failures += failure }
    }

    private fun pendingSourceCount(owner: Any): Int {
        val field = ViewerThreadPages::class.java.getDeclaredField("pending")
        field.isAccessible = true

        val pending = field.get(ViewerThreadPages) as Map<*, *>

        return (pending[owner] as Collection<*>?)?.size ?: 0
    }

    private fun Throwable.hasCause(cause: Throwable): Boolean {
        return generateSequence(this) { current -> current.cause }
            .any { current -> current === cause }
    }

    private class FakeViewerThread : ViewerThread {

        private val executor = Executors.newSingleThreadExecutor { task ->
            Thread(task, VIEWER_THREAD)
        }

        @Volatile
        var isOnline = true

        override val isPresent: Boolean get() = isOnline

        override fun execute(task: Runnable) {
            executor.execute(task)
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
    }

    private companion object {
        const val VIEWER_THREAD = "viewer-thread"
        const val TIMEOUT = 10L
    }
}
