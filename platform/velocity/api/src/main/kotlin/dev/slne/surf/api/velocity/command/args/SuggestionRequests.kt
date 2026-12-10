package dev.slne.surf.api.velocity.command.args

import com.mojang.brigadier.suggestion.Suggestions
import com.velocitypowered.api.command.CommandSource
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.velocity.command.args.SuggestionRequests.pending
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the suggestion futures of [SuspendCustomArgument] that are still running, per command
 * source.
 *
 * A source has one pending request: the futures started for one tab-complete input. A future that
 * starts for a different input cancels every future of the previous request, so a source that
 * tab-completes quickly leaves no superseded provider coroutine running. Futures started for the
 * same input by different owners, such as sibling argument nodes of one Brigadier request, run
 * side by side; a second future of the same owner replaces the first.
 *
 * A future leaves the registry when it completes. [cancelAll] cancels what a source still has
 * pending, for example when the player disconnects.
 *
 * Cancelling a future cancels its provider coroutine, because the futures are created by the
 * `future` coroutine builder. All members are thread-safe.
 */
@InternalSurfApi
object SuggestionRequests {

    private val pending = ConcurrentHashMap<CommandSource, PendingRequest>()

    /**
     * Registers [future] as a pending suggestion of [owner] for [source] and cancels the futures it
     * supersedes.
     *
     * @param input the full input of the tab-complete request that [future] answers
     * @param owner identifies the suggestion provider; two futures of one owner for the same
     *     input never run together
     */
    fun track(
        source: CommandSource,
        input: String,
        owner: Any,
        future: CompletableFuture<Suggestions>,
    ) {
        val superseded = ArrayList<CompletableFuture<Suggestions>>()

        pending.compute(source) { _, current ->
            val request = if (current != null && current.input == input) {
                current
            } else {
                if (current != null) {
                    superseded.addAll(current.futures.values)
                }

                PendingRequest(input)
            }

            val replaced = request.futures.put(owner, future)
            if (replaced != null) {
                superseded.add(replaced)
            }

            request
        }

        for (stale in superseded) {
            stale.cancel(true)
        }

        future.whenComplete { _, _ -> release(source, owner, future) }
    }

    /**
     * Cancels every pending suggestion future of [source].
     */
    fun cancelAll(source: CommandSource) {
        val request = pending.remove(source) ?: return

        for (future in request.futures.values) {
            future.cancel(true)
        }
    }

    internal fun hasPending(source: CommandSource): Boolean {
        return pending.containsKey(source)
    }

    private fun release(
        source: CommandSource,
        owner: Any,
        future: CompletableFuture<Suggestions>,
    ) {
        pending.computeIfPresent(source) { _, request ->
            request.futures.remove(owner, future)

            if (request.futures.isEmpty()) null else request
        }
    }

    /**
     * The futures started for [input], by owner. Only touched inside the atomic operations of
     * [pending].
     */
    private class PendingRequest(val input: String) {
        val futures = HashMap<Any, CompletableFuture<Suggestions>>()
    }
}
