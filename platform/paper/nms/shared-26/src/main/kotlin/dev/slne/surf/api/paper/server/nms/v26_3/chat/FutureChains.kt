package dev.slne.surf.api.paper.server.nms.v26_3.chat

import dev.slne.surf.api.paper.server.nms.v26_3.reflection.V26_3NmsReflections
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import net.minecraft.util.FutureChain
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

private val CHAIN_LOGGER = ComponentLogger.logger("SurfPaperNmsPlayerBridge Chat")

/**
 * Appends one link that runs [task] after every earlier link of this chain and holds every later
 * link until [task] calls `release`.
 *
 * The link replaces the chain's head with a single atomic swap. A link that another thread stored
 * before the swap is therefore never dropped by this call, and a link appended after the call
 * returns waits for `release`. `FutureChain.append` instead reads and writes the head separately
 * and can overwrite a concurrent update. The server's own appends stay plain accesses to a plain
 * field: one that read the head before the swap and writes it after still drops this link, and one
 * that does not yet observe the swap can bypass it.
 *
 * [task] runs on the chain's executor. A closed chain skips [task] and releases the link. A link
 * that fails to start, because [task] throws or the executor refuses it, is logged and released.
 * An earlier link that failed, which only a cancellation can cause, keeps failing the chain, as it
 * does for `FutureChain.append`: [task] is skipped and the failure passes on to every later link.
 *
 * @param task receives `release`, which may be called from any thread and more than once
 */
internal fun FutureChain.appendHeldLink(task: (release: () -> Unit) -> Unit) {
    val executor = V26_3NmsReflections.getExecutorFromFutureChain(this)
    val gate = CompletableFuture<Unit>()
    val previousHead = V26_3NmsReflections.futureChainHead.getAndSet(this, gate)

    previousHead.whenComplete { _, previousFailure ->
        if (previousFailure != null) {
            gate.completeExceptionally(previousFailure)
        } else {
            startHeldLink(executor, gate, task)
        }
    }
}

/**
 * Appends one link that runs [task] after every earlier link of this chain, with the guarantees of
 * [appendHeldLink], and releases it when [task] returns or throws.
 */
internal fun FutureChain.appendLink(task: () -> Unit) {
    appendHeldLink { release ->
        try {
            task()
        } finally {
            release()
        }
    }
}

private fun FutureChain.startHeldLink(
    executor: Executor,
    gate: CompletableFuture<Unit>,
    task: (release: () -> Unit) -> Unit,
) {
    try {
        executor.execute { runHeldLink(gate, task) }
    } catch (e: Throwable) {
        releaseAfterFailure(gate, e)
    }
}

private fun FutureChain.runHeldLink(
    gate: CompletableFuture<Unit>,
    task: (release: () -> Unit) -> Unit,
) {
    try {
        if (V26_3NmsReflections.isClosedFromFutureChain(this)) {
            gate.complete(Unit)
        } else {
            task { gate.complete(Unit) }
        }
    } catch (e: Throwable) {
        releaseAfterFailure(gate, e)
    }
}

private fun releaseAfterFailure(gate: CompletableFuture<Unit>, failure: Throwable) {
    try {
        CHAIN_LOGGER.error("A chat chain link failed", failure)
    } finally {
        gate.complete(Unit)
    }
}
