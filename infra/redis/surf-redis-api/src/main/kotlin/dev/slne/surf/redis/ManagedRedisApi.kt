package dev.slne.surf.redis

import dev.slne.surf.redis.credentials.RedisCredentialsProvider
import dev.slne.surf.redis.internal.RedissonConnectionKey
import dev.slne.surf.redis.internal.SharedRedissonClientRegistry
import dev.slne.surf.redis.util.InternalRedisAPI
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import org.jetbrains.annotations.Blocking
import org.redisson.config.Config

/**
 * The [RedisApi] that surf-api creates for a plugin context and for a hosted application.
 *
 * It is a sibling of [OwnedRedisApi], so no bean injects it as one. surf-api freezes and connects
 * it once its context has refreshed and disconnects it when the context closes; consumers see only
 * the [RedisApi] view.
 */
@InternalRedisAPI
class ManagedRedisApi internal constructor(
    config: Config,
    connectionKey: RedissonConnectionKey,
    pluginName: String,
    json: Json,
) : RedisApi(config, connectionKey, pluginName, json, SharedRedissonClientRegistry.instance) {

    /**
     * Acquires the Redis connection and starts all registered components.
     *
     * @throws IllegalStateException if the instance is not frozen, already connected or already
     * disconnected
     */
    @Blocking
    fun connect() {
        connectInstance()
    }

    /**
     * Locks the registration of structures and caches.
     *
     * @throws IllegalStateException if already frozen
     */
    fun freeze() {
        freezeInstance()
    }

    /**
     * Disposes the instance's resources and releases its share of the connection. Has no effect
     * when the instance is not connected.
     */
    @Blocking
    fun disconnect() {
        disconnectInstance()
    }

    @InternalRedisAPI
    companion object {

        /**
         * Creates the managed instance of [pluginName] with the default Redis credentials.
         */
        fun create(pluginName: String, serializerModule: SerializersModule): ManagedRedisApi {
            return RedisApi.instantiate(
                RedisCredentialsProvider.instance.redisURI(),
                pluginName,
                serializerModule,
            ) { config, key, json ->
                ManagedRedisApi(config, key, pluginName, json)
            }
        }
    }
}
