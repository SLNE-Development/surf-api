package dev.slne.surf.api.command.impl.suggestion

import com.mojang.brigadier.suggestion.Suggestions
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * The result of a suggestion request that has nothing to suggest.
 */
internal val NO_SUGGESTIONS: Suggestions = Suggestions.empty().join()

/**
 * The suggestion requests that are pending, per sender.
 *
 * A sender has one request at a time, for one input. The first node that is asked for another input
 * completes the futures of the previous request with no entries, which cancels their providers.
 * Nodes that answer the same input run side by side, and a node that answers it again replaces its
 * earlier future.
 *
 * A platform shares one instance between the compilers of all owners and calls [cancelAll] when a
 * sender disconnects. Any thread may use it. The requests of one sender have to arrive one after
 * the other, or an older one can supersede a newer one.
 */
@InternalSurfApi
class SuggestionRequests {
    private val pending = ConcurrentHashMap<Any, PendingRequest>()

    /**
     * Completes every pending request of the sender with [requestKey] with no entries.
     */
    fun cancelAll(requestKey: Any) {
        val request = pending.remove(requestKey) ?: return

        complete(request)
    }

    /**
     * Completes the pending futures of the sender with [requestKey] with no entries if they answer
     * another input than [input].
     */
    internal fun supersede(requestKey: Any, input: String) {
        val request = pending[requestKey] ?: return
        if (request.input == input) return

        if (pending.remove(requestKey, request)) {
            complete(request)
        }
    }

    private fun complete(request: PendingRequest) {
        for (future in request.futures.values) {
            future.complete(NO_SUGGESTIONS)
        }
    }

    /**
     * Registers [future] as the pending answer of [node] to [input] and completes the futures it
     * supersedes. [future] leaves the registry when it completes.
     */
    internal fun track(
        requestKey: Any,
        input: String,
        node: Any,
        future: CompletableFuture<Suggestions>,
    ) {
        val superseded = ArrayList<CompletableFuture<Suggestions>>()

        pending.compute(requestKey) { _, current ->
            val request = if (current != null && current.input == input) {
                current
            } else {
                if (current != null) {
                    superseded.addAll(current.futures.values)
                }

                PendingRequest(input)
            }

            val replaced = request.futures.put(node, future)
            if (replaced != null) {
                superseded.add(replaced)
            }

            request
        }

        for (stale in superseded) {
            stale.complete(NO_SUGGESTIONS)
        }

        future.whenComplete { _, _ -> release(requestKey, node, future) }
    }

    private fun release(requestKey: Any, node: Any, future: CompletableFuture<Suggestions>) {
        pending.computeIfPresent(requestKey) { _, request ->
            request.futures.remove(node, future)

            if (request.futures.isEmpty()) null else request
        }
    }

    /**
     * The futures that answer [input], by node. Only touched inside the atomic operations of
     * [pending] until the request is removed from it.
     */
    private class PendingRequest(val input: String) {
        val futures = HashMap<Any, CompletableFuture<Suggestions>>()
    }
}
