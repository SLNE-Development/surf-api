package dev.slne.surf.redis.sync

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.util.DisposableAware
import dev.slne.surf.redis.util.ManagedRedisComponent
import org.jetbrains.annotations.MustBeInvokedByOverriders
import org.redisson.client.codec.StringCodec
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.util.function.Tuple2
import java.util.concurrent.ConcurrentLinkedQueue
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

        /**
         * The patterns on which Redisson subscribes a `DeletedObjectListener` and an
         * `ExpiredObjectListener`.
         */
        private val KEYSPACE_EVENT_PATTERNS = listOf("__keyevent@*:del", "__keyevent@*:expired")
    }

    override val id = id.replace(":", "_")

    private val listeners = CopyOnWriteArrayList<ListenerRegistration>()
    protected val lock = ReentrantReadWriteLock()

    /**
     * The keyspace-event listener registrations, each of which replays the id of its listener.
     *
     * A disposal that overlaps a registration, as after a failed connect, waits for the id and
     * removes the listener. A registration adds here before it checks [isDisposed], so either the
     * disposal finds it or it subscribes nothing.
     */
    private val listenerRegistrations = ConcurrentLinkedQueue<Mono<Int>>()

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
        return Mono.defer {
            val registrations = registerListeners0().map { registration -> registration.cache() }
            listenerRegistrations.addAll(registrations)
            if (isDisposed) return@defer Mono.empty()

            Flux.merge(registrations)
                .doOnError { e ->
                    log.atSevere()
                        .withCause(e)
                        .log("Failed to register listeners for $id")
                }
                .then()
        }
    }

    private fun unregisterListeners(): Mono<Void> {
        return Flux.fromIterable(listenerRegistrations)
            .concatMap { registration ->
                registration
                    .onErrorComplete()
                    .flatMap { listenerId -> unregisterListener(listenerId) }
            }
            .doOnError { e ->
                log.atSevere()
                    .withCause(e)
                    .log("Failed to unregister listeners for $id")
            }
            .then()
    }

    /**
     * Subscribes the `DeletedObjectListener` and the `ExpiredObjectListener` of the structure.
     *
     * Disposal removes the returned listener ids from those two keyspace-event patterns only.
     */
    protected abstract fun registerListeners0(): List<Mono<Int>>

    /**
     * Removes the listener [id] from the underlying keyspace-event topics.
     *
     * Works around two defects of Redisson 4.8.0. `removeListener` of a bucket, map, set or list
     * removes the listener only from the channels of the object's own listener types, so the shared
     * client would keep every disposed structure reachable through the listeners that remain.
     * `removeListener` of a reactive pattern topic throws [NoSuchMethodException].
     */
    private fun unregisterListener(id: Int): Mono<Void> {
        return Flux.fromIterable(KEYSPACE_EVENT_PATTERNS)
            .concatMap { pattern ->
                Mono.fromCompletionStage {
                    api.rawRedisson
                        .getPatternTopic(pattern, StringCodec.INSTANCE)
                        .removeListenerAsync(id)
                }
            }
            .then()
    }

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

    /**
     * Replaces the local view with a remote snapshot and completes when it has.
     */
    protected abstract fun loadFromRemote(): Mono<Void>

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

    /**
     * Replaces the local view with [raw] without notifying the listeners.
     *
     * @return the changes from the replaced view to the new one, to be iterated outside [lock]
     */
    protected abstract fun overrideFromRemote(raw: R): Sequence<L>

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