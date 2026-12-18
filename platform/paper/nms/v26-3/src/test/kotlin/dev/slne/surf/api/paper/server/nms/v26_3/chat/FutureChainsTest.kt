package dev.slne.surf.api.paper.server.nms.v26_3.chat

import dev.slne.surf.api.paper.server.nms.v26_3.reflection.V26_3NmsReflections
import net.minecraft.util.FutureChain
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Checks that [appendHeldLink] and [appendLink] keep the chain moving in every outcome.
 */
class FutureChainsTest {

    @Test
    fun `a later link waits until the held link is released`() {
        val chain = FutureChain(Runnable::run)
        val releases = ArrayList<() -> Unit>()

        chain.appendHeldLink { release -> releases += release }

        val laterLinkRan = appendLaterLink(chain)

        assertFalse(laterLinkRan.await(200, TimeUnit.MILLISECONDS), "the link must be held")

        releases.single().invoke()
        releases.single().invoke()

        assertTrue(laterLinkRan.await(2, TimeUnit.SECONDS), "the link must run after release")
    }

    @Test
    fun `a task that throws does not stall later links`() {
        val chain = FutureChain(Runnable::run)

        chain.appendHeldLink { error("task failed") }

        assertTrue(appendLaterLink(chain).await(2, TimeUnit.SECONDS), "a later link must run")
    }

    @Test
    fun `a task that throws an Error does not stall later links`() {
        val chain = FutureChain(Runnable::run)

        chain.appendHeldLink { throw AssertionError("task failed") }

        assertTrue(appendLaterLink(chain).await(2, TimeUnit.SECONDS), "a later link must run")
    }

    @Test
    fun `an executor that refuses the link does not stall later links`() {
        val isRefusing = AtomicBoolean(true)
        val chain = FutureChain { command ->
            if (isRefusing.getAndSet(false)) {
                throw RejectedExecutionException("The executor is closed.")
            }

            command.run()
        }
        val hasTaskRun = AtomicBoolean()

        chain.appendHeldLink { hasTaskRun.set(true) }

        assertTrue(appendLaterLink(chain).await(2, TimeUnit.SECONDS), "a later link must run")
        assertFalse(hasTaskRun.get(), "the refused link must not run its task")
    }

    @Test
    fun `a closed chain skips the task and releases the link`() {
        val chain = FutureChain(Runnable::run)
        val hasTaskRun = AtomicBoolean()

        chain.close()
        chain.appendHeldLink { hasTaskRun.set(true) }

        assertFalse(hasTaskRun.get(), "a closed chain must skip the task")
        assertTrue(isHeadCompletedNormally(chain), "a closed chain must release the link")
    }

    @Test
    fun `a chain poisoned by a cancelled link skips the task as FutureChain does`() {
        val chain = poisonedChain()
        val hasTaskRun = AtomicBoolean()

        chain.appendHeldLink { hasTaskRun.set(true) }

        assertFalse(hasTaskRun.get(), "a poisoned chain must skip the task")
        assertTrue(isHeadFailed(chain), "a poisoned chain must keep failing")
    }

    @Test
    fun `an executor that refuses the link keeps a poisoned chain failing`() {
        val refusingChain = chainWithHeadOf(poisonedChain()) {
            throw RejectedExecutionException("The executor is closed.")
        }

        refusingChain.appendHeldLink { }

        assertTrue(isHeadFailed(refusingChain), "a refusing executor must not clear the poison")
    }

    @Test
    fun `appendLink releases the link after the task`() {
        val chain = FutureChain(Runnable::run)
        val hasTaskRun = AtomicBoolean()

        chain.appendLink { hasTaskRun.set(true) }

        assertTrue(hasTaskRun.get(), "the task must run")
        assertTrue(appendLaterLink(chain).await(2, TimeUnit.SECONDS), "a later link must run")
    }

    @Test
    fun `appendLink releases the link when the task throws`() {
        val chain = FutureChain(Runnable::run)

        chain.appendLink { error("task failed") }

        assertTrue(appendLaterLink(chain).await(2, TimeUnit.SECONDS), "a later link must run")
    }

    private fun poisonedChain(): FutureChain {
        val chain = FutureChain(Runnable::run)
        val cancelledLink = CompletableFuture<Unit>()
        cancelledLink.cancel(true)
        chain.append(cancelledLink) { }

        return chain
    }

    private fun chainWithHeadOf(source: FutureChain, executor: Executor): FutureChain {
        val chain = FutureChain(executor)
        val head = V26_3NmsReflections.futureChainHead.get(source)
        V26_3NmsReflections.futureChainHead.set(chain, head)

        return chain
    }

    private fun isHeadFailed(chain: FutureChain): Boolean {
        return V26_3NmsReflections.futureChainHead.get(chain).isCompletedExceptionally
    }

    private fun isHeadCompletedNormally(chain: FutureChain): Boolean {
        val head = V26_3NmsReflections.futureChainHead.get(chain)

        return head.isDone && !head.isCompletedExceptionally
    }

    private fun appendLaterLink(chain: FutureChain): CountDownLatch {
        val ran = CountDownLatch(1)
        chain.append(CompletableFuture.completedFuture(Unit)) { ran.countDown() }

        return ran
    }
}
