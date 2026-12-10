package dev.slne.surf.api.minestom.inventory.framework.view.pagination

import dev.slne.surf.api.inventory.framework.internal.ViewerThreadPages
import net.minestom.server.coordinate.Pos
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicReference

@EnvTest
class ViewerThreadSourcesTest {

    @Test
    fun `a page that completes off the tick thread is delivered on the next tick of the player`(
        env: Env,
    ) {
        val instance = env.createFlatInstance()
        val owner = Any()
        val player = env.createPlayer(instance, Pos.ZERO)
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliverOnThreadOf(owner, player, source)
        val renderThread = AtomicReference<Thread>()
        val schedulerThread = AtomicReference<Thread>()

        delivered.thenAccept { renderThread.set(Thread.currentThread()) }
        player.scheduler().scheduleNextTick { schedulerThread.set(Thread.currentThread()) }

        val completingThread = Thread { source.complete(listOf("a")) }
        completingThread.start()
        completingThread.join()

        assertFalse(delivered.isDone)

        env.tick()

        assertTrue(delivered.isDone)
        assertEquals(listOf("a"), delivered.get().toList())
        assertNotNull(schedulerThread.get())
        assertSame(schedulerThread.get(), renderThread.get())
        assertNotSame(completingThread, renderThread.get())

        ViewerThreadPages.cancel(owner)
    }

    @Test
    fun `a failed source delivers an empty page`(env: Env) {
        val instance = env.createFlatInstance()
        val owner = Any()
        val player = env.createPlayer(instance, Pos.ZERO)
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliverOnThreadOf(owner, player, source)

        source.completeExceptionally(IllegalStateException("boom"))
        env.tick()

        assertTrue(delivered.isDone)
        assertEquals(emptyList<String>(), delivered.get().toList())

        ViewerThreadPages.cancel(owner)
    }

    @Test
    fun `no page is delivered once the player is removed`(env: Env) {
        val instance = env.createFlatInstance()
        val owner = Any()
        val player = env.createPlayer(instance, Pos.ZERO)
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliverOnThreadOf(owner, player, source)

        player.remove()
        source.complete(listOf("a"))
        repeat(3) { env.tick() }

        assertFalse(delivered.isDone)

        ViewerThreadPages.cancel(owner)
    }

    @Test
    fun `cancelling the owner drops the page and cancels the loading`(env: Env) {
        val instance = env.createFlatInstance()
        val owner = Any()
        val player = env.createPlayer(instance, Pos.ZERO)
        val source = CompletableFuture<Iterable<String>>()
        val delivered = deliverOnThreadOf(owner, player, source)

        ViewerThreadPages.cancel(owner)
        repeat(3) { env.tick() }

        assertTrue(source.isCancelled)
        assertFalse(delivered.isDone)
    }
}
