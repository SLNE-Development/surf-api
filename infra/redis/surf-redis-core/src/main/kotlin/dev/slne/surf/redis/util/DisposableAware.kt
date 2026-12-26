package dev.slne.surf.redis.util

import kotlinx.coroutines.Job
import reactor.core.Disposable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

abstract class DisposableAware : Disposable {
    private val disposables = ConcurrentHashMap.newKeySet<Disposable>()
    private val disposed = AtomicBoolean(false)

    final override fun isDisposed(): Boolean = disposed.get()

    final override fun dispose() {
        if (!disposed.compareAndSet(false, true)) return

        try {
            dispose0()
        } finally {
            for (disposable in disposables) {
                disposeIfTracked(disposable)
            }
        }
    }

    protected abstract fun dispose0()

    /**
     * Disposes [disposable] together with this component, or at once if the component is already
     * disposed.
     */
    protected fun trackDisposable(disposable: Disposable) {
        disposables.add(disposable)

        if (disposed.get()) {
            disposeIfTracked(disposable)
        }
    }

    /**
     * Cancels [job] when this component disposes, like [trackDisposable].
     */
    protected fun trackJob(job: Job) {
        trackDisposable { job.cancel() }
    }

    /**
     * Disposes [disposable] if it is still tracked.
     *
     * Removing the handle claims it, so it is disposed once when [dispose] and [trackDisposable]
     * reach it at the same time.
     */
    private fun disposeIfTracked(disposable: Disposable) {
        if (disposables.remove(disposable)) {
            disposable.dispose()
        }
    }
}