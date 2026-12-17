package dev.slne.surf.redis

import dev.slne.surf.redis.internal.RedissonConnectionKey
import dev.slne.surf.redis.internal.SharedRedissonClientRegistry
import kotlinx.serialization.json.Json
import org.jetbrains.annotations.Blocking
import org.redisson.config.Config

/**
 * A [RedisApi] whose lifecycle belongs to its creator.
 *
 * [RedisApi.create] returns it. surf-api's managed `RedisApi` is no `OwnedRedisApi`, so a bean
 * cannot inject this type.
 *
 * ## Lifecycle
 * The lifecycle has four steps:
 * 1. Create an instance via [RedisApi.create]
 * 2. Create sync structures and caches
 * 3. Call [freeze] to lock configuration
 * 4. Call [connect] to acquire the Redis connection and start all registered features
 *
 * Use [freezeAndConnect] as a convenience for steps 3 and 4.
 *
 * Call [disconnect] or [close] to dispose the instance's resources and release its share of the
 * connection. A violation of this order fails with [IllegalStateException].
 */
class OwnedRedisApi internal constructor(
    config: Config,
    connectionKey: RedissonConnectionKey,
    pluginName: String,
    json: Json,
    registry: SharedRedissonClientRegistry = SharedRedissonClientRegistry.instance,
) : RedisApi(config, connectionKey, pluginName, json, registry), AutoCloseable {

    /**
     * Acquires the Redis connection and starts all registered features.
     *
     * A successful connect cannot be repeated; a disconnected instance cannot reconnect because its
     * managed structures and coroutine scopes have been disposed. Create a new instance for a later
     * connection lifecycle.
     * The API must be [freeze]d before connecting to ensure registrations are complete.
     *
     * During connection:
     * - a lease on the shared Redisson client for this connection configuration is acquired; the
     *   client is created if no other [RedisApi] currently uses it
     * - [redisson] and [redissonReactive] become available
     * - all previously created sync structures are initialized
     *
     * If the connection cannot be acquired, nothing is retained and the instance may retry. If a
     * component fails to initialize afterwards, the instance disposes its resources, releases the
     * connection and becomes terminally disconnected. Other instances sharing the connection are
     * not affected in either case.
     *
     * @throws IllegalStateException if the API is not frozen, already connected or already
     * disconnected
     */
    @Blocking
    fun connect(): OwnedRedisApi {
        connectInstance()

        return this
    }

    /**
     * Convenience method that calls [freeze] and then [connect].
     */
    @Blocking
    fun freezeAndConnect(): OwnedRedisApi {
        freeze()

        return connect()
    }

    /**
     * Freezes this API instance and prevents further registrations.
     *
     * After freezing:
     * - creating sync structures via `createSync*` and caches via `createSimple*` is no longer
     *   allowed
     * - [connect] may be called
     *
     * @throws IllegalStateException if already frozen
     */
    fun freeze() {
        freezeInstance()
    }

    /**
     * Disposes all resources created by this API and releases its share of the Redis connection.
     *
     * This method is safe to call multiple times; if not connected it has no effect. Disconnect is
     * terminal for this instance. A disconnect that overlaps a running [connect] waits for it to
     * finish first.
     *
     * On disconnect:
     * - all sync structures are disposed
     * - the internal sync structure coroutine scope is cancelled
     * - the shared Redisson client is released; it is shut down only if no other [RedisApi] still
     *   uses it
     */
    @Blocking
    fun disconnect() {
        disconnectInstance()
    }

    /**
     * Calls [disconnect].
     */
    @Blocking
    override fun close() {
        disconnect()
    }
}
