package dev.slne.surf.redis

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.surfBean
import dev.slne.surf.redis.cache.RedisSetIndexes
import dev.slne.surf.redis.cache.SimpleRedisCache
import dev.slne.surf.redis.cache.SimpleSetRedisCache
import dev.slne.surf.redis.codec.RedisCodec
import dev.slne.surf.redis.internal.RedissonConfigDetails
import dev.slne.surf.redis.internal.RedissonConnectionKey
import dev.slne.surf.redis.sync.list.SyncList
import dev.slne.surf.redis.sync.map.SyncMap
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.value.SyncValue
import dev.slne.surf.redis.util.InternalRedisAPI
import io.netty.channel.MultiThreadIoEventLoopGroup
import kotlinx.serialization.KSerializer
import org.redisson.config.Config
import java.util.concurrent.ExecutorService
import kotlin.time.Duration

@InternalRedisAPI
interface RedisComponentProvider {

    val eventLoopGroup: MultiThreadIoEventLoopGroup
    val redissonExecutorService: ExecutorService

    val clientId: String

    /**
     * Creates the origin id that a sync structure, a cache or a wakeup bus stamps on the events it
     * writes and uses to skip them when it reads them back.
     *
     * Every call returns a new id. It starts with [clientId], which keeps ids unique across
     * processes, and ends with a process-wide sequence number. An id is never blank and contains
     * no NUL character.
     */
    fun createOriginId(): String

    fun createRedissonConfig(details: RedissonConfigDetails): Config

    fun createRedissonConnectionKey(details: RedissonConfigDetails): RedissonConnectionKey {
        return RedissonConnectionKey.of(details.redisURI)
    }

    fun tryExtractPluginNameFromClass(clazz: Class<*>): String

    fun <K : Any, V : Any> createSimpleRedisCache(
        namespace: String,
        serializer: KSerializer<V>,
        ttl: Duration,
        negativeTtl: Duration?,
        keyToString: (K) -> String,
        redisApi: RedisApi,
    ): SimpleRedisCache<K, V>

    fun <T : Any> createSimpleSetRedisCache(
        namespace: String,
        serializer: KSerializer<T>,
        ttl: Duration,
        negativeTtl: Duration?,
        idOf: (T) -> String,
        indexes: RedisSetIndexes<T>,
        redisApi: RedisApi,
    ): SimpleSetRedisCache<T>

    fun <E : Any> createSyncList(
        id: String,
        elementSerializer: KSerializer<E>,
        ttl: Duration,
        api: RedisApi,
    ): SyncList<E>

    fun <E : Any> createSyncList(
        id: String,
        codec: RedisCodec<E>,
        ttl: Duration,
        api: RedisApi,
    ): SyncList<E>

    fun <E : Any> createSyncSet(
        id: String,
        elementSerializer: KSerializer<E>,
        ttl: Duration,
        api: RedisApi,
    ): SyncSet<E>

    fun <E : Any> createSyncSet(
        id: String,
        codec: RedisCodec<E>,
        ttl: Duration,
        api: RedisApi,
    ): SyncSet<E>

    fun <T : Any> createSyncValue(
        id: String,
        serializer: KSerializer<T>,
        defaultValue: T,
        ttl: Duration,
        api: RedisApi,
    ): SyncValue<T>

    fun <T : Any> createSyncValue(
        id: String,
        codec: RedisCodec<T>,
        defaultValue: T,
        ttl: Duration,
        api: RedisApi,
    ): SyncValue<T>

    fun <K : Any, V : Any> createSyncMap(
        id: String,
        keySerializer: KSerializer<K>,
        valueSerializer: KSerializer<V>,
        ttl: Duration,
        api: RedisApi,
    ): SyncMap<K, V>

    fun <K : Any, V : Any> createSyncMap(
        id: String,
        keyCodec: RedisCodec<K>,
        valueCodec: RedisCodec<V>,
        ttl: Duration,
        api: RedisApi,
    ): SyncMap<K, V>

    @InternalRedisAPI
    companion object {
        @InternalSurfApi
        val instance by surfBean<RedisComponentProvider>()
    }
}
