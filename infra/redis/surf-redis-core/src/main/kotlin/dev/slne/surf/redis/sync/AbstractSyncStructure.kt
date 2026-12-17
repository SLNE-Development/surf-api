package dev.slne.surf.redis.sync

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.util.DisposableAware
import dev.slne.surf.redis.util.ManagedRedisComponent
import org.jetbrains.annotations.MustBeInvokedByOverriders
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.util.function.Tuple2
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.time.Duration

abstract class AbstractSyncStructure<L, R : AbstractSyncStructure.VersionedSnapshot>(
    protected val api: RedisApi,
    id: String,
    override val ttl: Duration,
) : DisposableAware(), SyncStructure<L>, ManagedRedisComponent {
    companion object {
        const val NAMESPACE = "surf-redis:sync:"
        private val log = logger()
    }

    override val id = id.replace(":", "_")

    private val listeners = CopyOnWriteArrayList<ListenerRegistration>()
    protected val lock = ReentrantReadWriteLock()

    private val listenerIds = ConcurrentHashMap.newKeySet<Int>()

    @MustBeInvokedByOverriders
    override fun init(): Mono<Void> {
        return registerListeners()
            .then(loadFromRemote())
            .doOnError { throwable ->
                log.atSevere()
                    .withCause(throwable)
                    .log("Failed to initialize synchronized structure '$id'")
            }
    }

    private fun registerListeners(): Mono<Void> {
        return Flux.merge(registerListeners0())
            .doOnError { e ->
                log.atSevere()
                    .withCause(e)
                    .log("Failed to register listeners for $id")
            }
            .doOnNext { listenerIds.add(it) }
            .then()
    }

    private fun unregisterListeners(): Mono<Void> {
        return Flux.fromIterable(listenerIds)
            .concatMap { unregisterListener(it).thenReturn(it) }
            .doOnError { e ->
                log.atSevere()
                    .withCause(e)
                    .log("Failed to unregister listeners for $id")
            }
            .doOnNext { listenerIds.remove(it) }
            .then()
    }

    protected abstract fun registerListeners0(): List<Mono<Int>>
    protected abstract fun unregisterListener(id: Int): Mono<*>

    @MustBeInvokedByOverriders
    override fun dispose0() {
        unregisterListeners().block()
    }

    override fun addListener(listener: (L) -> Unit): AutoCloseable {
        val registration = ListenerRegistration(listener)
        listeners += registration

        return registration
    }

    protected fun notifyListeners(value: L) {
        for (registration in listeners) {
            try {
                registration.listener(value)
            } catch (e: Throwable) {
                log.atSevere()
                    .withCause(e)
                    .log("Error notifying listener for $id")
            }
        }
    }

    protected fun loadFromRemote(): Mono<Void> {
        return loadRemoteSnapshot()
            .doOnNext(::overrideFromRemote)
            .then()
    }

    /**
     * Reads the current remote snapshot without applying it locally.
     */
    protected fun loadRemoteSnapshot(): Mono<R> {
        return loadFromRemote0()
            .switchIfEmpty(
                Mono.error(
                    IllegalStateException(
                        "Remote snapshot for synchronized structure '$id' returned no result",
                    ),
                ),
            )
    }

    protected abstract fun loadFromRemote0(): Mono<R>
    protected abstract fun overrideFromRemote(raw: R)

    private inner class ListenerRegistration(val listener: (L) -> Unit) : AutoCloseable {
        override fun close() {
            listeners.remove(this)
        }
    }

    interface VersionedSnapshot {
        val version: Long
    }

    data class SimpleVersionedSnapshot<V>(
        val value: V,
        override val version: Long,
    ) : VersionedSnapshot {
        companion object {
            fun <V : Any> fromTuple(
                tuple: Tuple2<V, Long>,
            ): SimpleVersionedSnapshot<V> {
                return SimpleVersionedSnapshot(tuple.t1, tuple.t2)
            }
        }
    }
}