package dev.slne.surf.api.inventory.framework.internal

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * The thread that owns the viewer of a view, as the platform schedules it.
 *
 * Implemented by the platform modules for [ViewerThreadPages].
 */
@InternalSurfApi
interface ViewerThread {

    /**
     * Whether the viewer is still online.
     *
     * Called on the viewer's owning thread, from inside [execute].
     */
    val isPresent: Boolean

    /**
     * Runs [task] on the viewer's owning thread, in place if the calling thread owns the viewer.
     *
     * [task] never runs if the viewer is removed before it would.
     */
    fun execute(task: Runnable)
}

/**
 * Hands the pages of asynchronous pagination sources to the thread that owns the viewer.
 *
 * Inventory Framework renders a page on the thread that completes the page's source. A source
 * completes on whatever thread loaded it, so every source goes through [deliver], which completes
 * the future Inventory Framework sees on the viewer's owning thread, or not at all.
 *
 * Thread-safe.
 */
@InternalSurfApi
object ViewerThreadPages {

    private val pending = ConcurrentHashMap<Any, MutableSet<PendingSource>>()

    /**
     * Wraps [source] so that the returned future completes on the thread of [viewer].
     *
     * The returned future never fails: a failed or cancelled [source] completes it with an empty
     * page after [onFailure] reported the failure once. It does not complete if the viewer is gone
     * when [source] completes, or leaves before the viewer's thread picks the page up, or if
     * [cancel] dropped [source] for [owner].
     *
     * [source] stays registered for [owner] until the viewer's thread picks its page up, so a
     * [cancel] between completion and hand-over still drops the page. A hand-over that never runs
     * leaves the registration in place until [cancel].
     *
     * @param owner identifies the view session the source belongs to, for [cancel]
     * @param onFailure called on the viewer's thread with the failure of [source]
     */
    fun <T> deliver(
        owner: Any,
        source: CompletableFuture<Iterable<T>>,
        viewer: ViewerThread,
        onFailure: (Throwable) -> Unit,
    ): CompletableFuture<Iterable<T>> {
        val delivered = CompletableFuture<Iterable<T>>()
        val entry = PendingSource(source)

        pending.compute(owner) { _, entries ->
            val registered = entries ?: ConcurrentHashMap.newKeySet()

            registered += entry
            registered
        }

        source.whenComplete { items, failure ->
            if (entry.isDropped) return@whenComplete

            viewer.execute {
                forget(owner, entry)

                if (entry.isDropped || !viewer.isPresent) return@execute

                completePage(delivered, items, failure, onFailure)
            }
        }

        return delivered
    }

    /**
     * Drops every source of [owner] that has not completed and cancels its loading.
     *
     * Their pages are never delivered.
     */
    fun cancel(owner: Any) {
        val entries = pending.remove(owner) ?: return

        for (entry in entries) {
            entry.drop()
        }
    }

    private fun <T> completePage(
        delivered: CompletableFuture<Iterable<T>>,
        items: Iterable<T>?,
        failure: Throwable?,
        onFailure: (Throwable) -> Unit,
    ) {
        if (failure == null) {
            delivered.complete(items ?: emptyList())

            return
        }

        onFailure(failure)
        delivered.complete(emptyList())
    }

    private fun forget(owner: Any, entry: PendingSource) {
        pending.computeIfPresent(owner) { _, entries ->
            entries.remove(entry)
            entries.takeIf { it.isNotEmpty() }
        }
    }

    private class PendingSource(private val source: CompletableFuture<*>) {

        @Volatile
        var isDropped = false
            private set

        fun drop() {
            isDropped = true
            source.cancel(true)
        }
    }
}
