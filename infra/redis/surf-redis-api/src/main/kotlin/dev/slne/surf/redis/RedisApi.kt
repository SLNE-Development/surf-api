package dev.slne.surf.redis

import com.github.benmanes.caffeine.cache.Caffeine
import dev.slne.surf.api.common.util.getCallerClass
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.serialization.SurfSerializerModule
import dev.slne.surf.api.serialization.java.uuid.JavaUUIDStringSerializer
import dev.slne.surf.redis.cache.RedisSetIndexes
import dev.slne.surf.redis.cache.SimpleRedisCache
import dev.slne.surf.redis.cache.SimpleSetRedisCache
import dev.slne.surf.redis.codec.RedisCodec
import dev.slne.surf.redis.credentials.RedisCredentialsProvider
import dev.slne.surf.redis.internal.*
import dev.slne.surf.redis.sync.SyncStructure
import dev.slne.surf.redis.sync.list.SyncList
import dev.slne.surf.redis.sync.map.SyncMap
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.value.SyncValue
import dev.slne.surf.redis.util.InternalRedisAPI
import dev.slne.surf.redis.util.ManagedRedisComponent
import kotlinx.coroutines.*
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.modules.EmptySerializersModule
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.contextual
import kotlinx.serialization.modules.overwriteWith
import kotlinx.serialization.serializer
import org.jetbrains.annotations.Blocking
import org.redisson.api.RedissonClient
import org.redisson.api.RedissonReactiveClient
import org.redisson.api.redisnode.RedisNodes
import org.redisson.config.Config
import org.redisson.config.ConfigSupport
import org.redisson.misc.RedisURI
import reactor.core.publisher.Mono
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.time.Duration

/**
 * Central entry point for surf-redis.
 *
 * `RedisApi` wires up the higher-level surf-redis features on top of a Redisson client:
 * - replicated in-memory data structures ([SyncList], [SyncSet], [SyncMap], [SyncValue])
 * - simple cache helpers ([SimpleRedisCache], [SimpleSetRedisCache])
 *
 * Messaging (events and request/response) is provided by surf-nats.
 *
 * This class is the consumer view and offers no lifecycle: it creates structures and caches and
 * reads the connection state. The lifecycle belongs to the owner of an instance, which is either
 * surf-api or the caller of [create]; see [OwnedRedisApi].
 *
 * ## Connection sharing
 * Every `RedisApi` in the process whose connection configuration is equivalent (same endpoint,
 * transport and credentials, see [RedissonConnectionKey]) shares one physical Redisson client and
 * connection pool. The client is created by the first instance that connects and shut down when the
 * last instance using it disconnects. Sharing is limited to the connection: sync structures, caches
 * and coroutine scopes belong to the individual instance, and
 * connecting or disconnecting one instance never affects another.
 *
 * ## Usage in a surf-api plugin
 * Every plugin context holds a managed `RedisApi`. A bean injects it and creates its sync
 * structures and caches while the context refreshes: in a constructor, a property initializer or a
 * `@Bean` method. surf-api freezes and connects the instance right after the context has refreshed,
 * and disconnects it when the context closes.
 *
 * ```
 * @Service
 * class OnlineService(redis: RedisApi) {
 *     private val online = redis.createSyncSet<UUID>("online-players")
 * }
 * ```
 *
 * A structure created after the instance is frozen fails with [IllegalStateException].
 *
 * ## Availability
 * surf-api provides Redis on Paper, Velocity and Minestom only; there is no standalone module.
 */
@Suppress("unused")
sealed class RedisApi(
    private val config: Config,
    private val connectionKey: RedissonConnectionKey,
    pluginName: String,
    /**
     * JSON instance used internally for (de-)serialization.
     */
    val json: Json,
    private val registry: SharedRedissonClientRegistry,
) {
    private val parsedConfig = ConfigSupport.getConfig(config)

    private val ownerName = "${parsedConfig.clientName}-$pluginName"

    @Volatile
    private var lease: SharedRedissonClientRegistry.Lease? = null

    private val sharedClient: SharedRedissonClient
        get() = lease?.client ?: error("RedisApi '$ownerName' is not connected")

    /**
     * Guarded view of the Redisson client shared with every [RedisApi] using an equivalent
     * connection.
     *
     * Every call fails with [IllegalStateException] unless this instance is
     * [connected][isConnected], so the view never reaches a client that is not yet open or already
     * released. `shutdown` is refused with [UnsupportedOperationException], because the client is
     * owned by surf-api.
     *
     * The guard covers the calls on the client itself. Objects the client hands out, such as an
     * `RBucket` or a client from `reactive()`, are the shared client's own and are not guarded.
     */
    val redisson: RedissonClient = GuardedRedissonClient.create(
        type = RedissonClient::class.java,
        pluginName = pluginName,
        isConnected = ::isConnected,
        target = { sharedClient.redisson },
    )

    /**
     * Reactive view of [redisson], guarded the same way.
     */
    val redissonReactive: RedissonReactiveClient = GuardedRedissonClient.create(
        type = RedissonReactiveClient::class.java,
        pluginName = pluginName,
        isConnected = ::isConnected,
        target = { sharedClient.redissonReactive },
    )

    /**
     * The shared client without the guard, for calls that [rawRedissonReactive] does not support.
     *
     * @throws IllegalStateException if this instance holds no connection
     */
    @InternalRedisAPI
    val rawRedisson: RedissonClient
        get() = sharedClient.redisson

    /**
     * The shared reactive client without the guard, for components that also run while this
     * instance connects and disconnects.
     *
     * @throws IllegalStateException if this instance holds no connection
     */
    @InternalRedisAPI
    val rawRedissonReactive: RedissonReactiveClient
        get() = sharedClient.redissonReactive

    /**
     * Identifier of the current client/node as provided by the component provider.
     *
     * Every [RedisApi] of the process returns the same value.
     */
    val clientId get() = RedisComponentProvider.instance.clientId

    private val syncStructureScope = CoroutineScope(
        Dispatchers.Default
            + SupervisorJob()
            + CoroutineName("surf-redis-sync-structures-$ownerName")
            + CoroutineExceptionHandler { context, throwable ->
            log.atSevere()
                .withCause(throwable)
                .log(
                    "Uncaught exception in Redis sync structure coroutine (context: ${
                        context.toString().replace("{", "[").replace("}", "]")
                    })",
                )
        },
    )

    private val components = Caffeine.newBuilder().weakKeys().build<ManagedRedisComponent, Unit>()

    @Volatile
    private var frozen = false

    @Volatile
    private var connectionState = ConnectionState.NEW

    private val lifecycleLock = ReentrantLock()

    private enum class ConnectionState {
        NEW,
        CONNECTED,
        DISCONNECTING,
        DISCONNECTED
    }

    companion object {
        private val log = logger()

        /**
         * Creates an [OwnedRedisApi] using the given [redisURI].
         *
         * This is the most explicit factory method. The [pluginName] is used for
         * identification and logging purposes and is typically derived automatically
         * via the caller when not provided explicitly.
         *
         * @param redisURI Redis connection URI.
         * @param pluginName Logical name of the calling plugin or component.
         * @param serializerModule Additional serializers to be included in the internal [Json]
         * instance. They override surf-api's defaults, except the UUID-as-string serializer.
         */
        fun create(
            redisURI: RedisURI,
            pluginName: String,
            serializerModule: SerializersModule,
        ): OwnedRedisApi {
            return instantiate(redisURI, pluginName, serializerModule) { config, key, json ->
                OwnedRedisApi(config, key, pluginName, json)
            }
        }

        /**
         * Creates an [OwnedRedisApi] using the given [redisURI].
         *
         * The plugin name is resolved automatically from the calling class.
         *
         * @param redisURI Redis connection URI.
         * @param serializerModule Additional serializers to be included in the internal [Json]
         * instance. They override surf-api's defaults, except the UUID-as-string serializer.
         */
        fun create(
            redisURI: RedisURI,
            serializerModule: SerializersModule = EmptySerializersModule(),
        ): OwnedRedisApi = create(redisURI, getCallingPluginName(), serializerModule)

        /**
         * Creates an [OwnedRedisApi] using credentials provided by
         * [RedisCredentialsProvider].
         *
         * The plugin name is resolved automatically from the calling class.
         *
         * @param serializerModule Additional serializers to be included in the internal [Json]
         * instance. They override surf-api's defaults, except the UUID-as-string serializer.
         */
        fun create(
            serializerModule: SerializersModule = EmptySerializersModule(),
        ): OwnedRedisApi {
            return create(
                RedisCredentialsProvider.instance.redisURI(),
                getCallingPluginName(),
                serializerModule,
            )
        }

        /**
         * Creates an [OwnedRedisApi] using the default Redis credentials.
         *
         * @param pluginName Logical name of the calling plugin or component.
         */
        fun create(pluginName: String): OwnedRedisApi {
            return create(
                RedisCredentialsProvider.instance.redisURI(),
                pluginName,
                EmptySerializersModule(),
            )
        }

        /**
         * Creates an [OwnedRedisApi] using the default Redis credentials.
         *
         * @param pluginName Logical name of the calling plugin or component.
         * @param serializerModule Additional serializers to be included in the internal [Json]
         * instance. They override surf-api's defaults, except the UUID-as-string serializer.
         */
        fun create(pluginName: String, serializerModule: SerializersModule): OwnedRedisApi {
            return create(
                RedisCredentialsProvider.instance.redisURI(),
                pluginName,
                serializerModule,
            )
        }

        internal fun <T : RedisApi> instantiate(
            redisURI: RedisURI,
            pluginName: String,
            serializerModule: SerializersModule,
            constructor: (Config, RedissonConnectionKey, Json) -> T,
        ): T {
            val details = RedissonConfigDetails(
                redisURI = redisURI,
                serializerModule = serializerModule,
                pluginName = pluginName,
            )

            val components = RedisComponentProvider.instance

            return constructor(
                components.createRedissonConfig(details),
                components.createRedissonConnectionKey(details),
                createJson(serializerModule),
            )
        }

        /**
         * Creates the [Json] of an instance.
         *
         * The contextual serializers of [serializerModule] override those of
         * [SurfSerializerModule.all]; only the UUID-as-string serializer overrides both.
         */
        internal fun createJson(serializerModule: SerializersModule): Json {
            return Json {
                ignoreUnknownKeys = true
                namingStrategy = JsonNamingStrategy.SnakeCase
                encodeDefaults = true
                serializersModule = SurfSerializerModule.all
                    .overwriteWith(serializerModule)
                    .overwriteWith(
                        SerializersModule {
                            // UUID as string rather than byte array
                            contextual(JavaUUIDStringSerializer)
                        },
                    )
            }
        }

        private fun getCallingPluginName(): String {
            val caller = getCallerClass() ?: return "Unknown"

            return RedisComponentProvider.instance.tryExtractPluginNameFromClass(caller)
        }
    }

    @Blocking
    internal fun connectInstance() {
        lifecycleLock.withLock {
            check(isFrozen()) { "RedisApi '$ownerName' must be frozen before it connects" }
            check(connectionState != ConnectionState.CONNECTED) {
                "RedisApi '$ownerName' is already connected"
            }
            check(connectionState == ConnectionState.NEW) {
                "RedisApi '$ownerName' cannot reconnect after a disconnect"
            }

            log.atInfo()
                .log("Connecting %s to Redis...", ownerName)

            val lease = registry.acquire(connectionKey, ownerName, config)
            this.lease = lease
            connectionState = ConnectionState.CONNECTED

            try {
                initializeComponents()
            } catch (failure: Throwable) {
                connectionState = ConnectionState.DISCONNECTING

                try {
                    disposeManagedResources()
                } catch (cleanupFailure: Throwable) {
                    failure.addSuppressed(cleanupFailure)
                }

                connectionState = ConnectionState.DISCONNECTED
                this.lease = null

                try {
                    lease.release()
                } catch (releaseFailure: Throwable) {
                    failure.addSuppressed(releaseFailure)
                }

                throw failure
            }
        }
    }

    @Blocking
    private fun initializeComponents() {
        val components = this.components.asMap().keys

        if (components.isEmpty()) {
            log.atInfo()
                .log("No Redis components registered; skipping initialization step.")

            return
        }

        Mono.`when`(
            components.map { component ->
                initialize(component)
            },
        ).doOnError { throwable ->
            log.atSevere()
                .withCause(throwable)
                .log(
                    "RedisApi failed to connect because a component could not be initialized.",
                )
        }.block()
    }

    private fun initialize(component: ManagedRedisComponent): Mono<Void> {
        return component.init()
            .doOnError { throwable ->
                log.atSevere()
                    .withCause(throwable)
                    .log(
                        "Failed to initialize Redis component: %s",
                        component::class.qualifiedName ?: component.toString(),
                    )
            }
    }

    internal fun freezeInstance() {
        check(!isFrozen()) { "RedisApi '$ownerName' is already frozen" }

        frozen = true
    }

    /**
     * @return `true` if this API instance has been frozen and no further registrations are allowed.
     */
    fun isFrozen(): Boolean = frozen

    @Blocking
    internal fun disconnectInstance() {
        lifecycleLock.withLock {
            if (connectionState != ConnectionState.CONNECTED) return

            connectionState = ConnectionState.DISCONNECTING

            var failure: Throwable? = null

            try {
                disposeManagedResources()
            } catch (disposeFailure: Throwable) {
                failure = disposeFailure
            }

            connectionState = ConnectionState.DISCONNECTED

            val heldLease = lease
            lease = null

            try {
                heldLease?.release()
            } catch (releaseFailure: Throwable) {
                if (failure == null) failure = releaseFailure else failure.addSuppressed(
                    releaseFailure,
                )
            }

            failure?.let { throw it }
        }
    }

    private fun disposeManagedResources() {
        var cleanupFailure: Throwable? = null
        fun cleanup(action: () -> Unit) {
            try {
                action()
            } catch (failure: Throwable) {
                val current = cleanupFailure
                if (current == null) cleanupFailure = failure else current.addSuppressed(failure)
            }
        }

        val components = this.components.asMap().keys

        for (component in components) {
            cleanup(component::dispose)
        }

        components.clear()

        cleanup { syncStructureScope.cancel("RedisApi disconnected") }

        cleanupFailure?.let { throw it }
    }

    /**
     * Indicates whether this instance holds the Redis connection and is not disconnecting.
     *
     * This does not guarantee Redis availability; it only reflects the local lifecycle state of
     * this instance, independent of other instances sharing the same client.
     */
    fun isConnected(): Boolean = connectionState == ConnectionState.CONNECTED

    /**
     * Performs an active health check against Redis.
     *
     * Sends a `PING` and waits for the response.
     *
     * @return `true` if Redis responds successfully, `false` otherwise.
     */
    suspend fun isAlive(): Boolean {
        return try {
            withContext(Dispatchers.IO) {
                sharedClient.redisson.getRedisNodes(RedisNodes.SINGLE).pingAll()
            }
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            false
        }
    }

    /**
     * Creates a new [SyncList] instance identified by [id].
     *
     * Must be called before the instance is frozen.
     *
     * @param id Logical identifier used by the structure (typically part of the Redis key
     * namespace).
     * @param ttl Time-to-live used by the structure implementation.
     */
    inline fun <reified E : Any> createSyncList(
        id: String,
        ttl: Duration = SyncList.DEFAULT_TTL,
    ): SyncList<E> = createSyncList(id, json.serializersModule.serializer(), ttl)

    /**
     * Creates a new [SyncList] instance identified by [id].
     *
     * Must be called before the instance is frozen.
     *
     * @param id Logical identifier used by the structure (typically part of the Redis key
     * namespace).
     * @param elementSerializer Serializer used for elements.
     * @param ttl Time-to-live used by the structure implementation.
     */
    fun <E : Any> createSyncList(
        id: String,
        elementSerializer: KSerializer<E>,
        ttl: Duration = SyncList.DEFAULT_TTL,
    ): SyncList<E> {
        return createSyncStructure {
            RedisComponentProvider.instance.createSyncList(id, elementSerializer, ttl, this)
        }
    }

    /**
     * Creates a [SyncList] whose elements are encoded directly with [codec].
     *
     * Every client using the same [id] must use a codec with the same stable ID and version.
     * Incompatible configurations are rejected when the instance connects.
     */
    fun <E : Any> createSyncList(
        id: String,
        codec: RedisCodec<E>,
        ttl: Duration = SyncList.DEFAULT_TTL,
    ): SyncList<E> {
        return createSyncStructure {
            RedisComponentProvider.instance.createSyncList(id, codec, ttl, this)
        }
    }

    /**
     * Creates a new [SyncSet] instance identified by [id].
     *
     * Must be called before the instance is frozen.
     */
    inline fun <reified E : Any> createSyncSet(
        id: String,
        ttl: Duration = SyncSet.DEFAULT_TTL,
    ): SyncSet<E> = createSyncSet(id, json.serializersModule.serializer(), ttl)

    /**
     * Creates a new [SyncSet] instance identified by [id].
     *
     * Must be called before the instance is frozen.
     */
    fun <E : Any> createSyncSet(
        id: String,
        elementSerializer: KSerializer<E>,
        ttl: Duration = SyncSet.DEFAULT_TTL,
    ): SyncSet<E> {
        return createSyncStructure {
            RedisComponentProvider.instance.createSyncSet(id, elementSerializer, ttl, this)
        }
    }

    /**
     * Creates a [SyncSet] whose elements are encoded directly with [codec].
     * Incompatible codec identities for the same [id] fail when the instance connects.
     */
    fun <E : Any> createSyncSet(
        id: String,
        codec: RedisCodec<E>,
        ttl: Duration = SyncSet.DEFAULT_TTL,
    ): SyncSet<E> {
        return createSyncStructure {
            RedisComponentProvider.instance.createSyncSet(id, codec, ttl, this)
        }
    }

    /**
     * Creates a new [SyncValue] instance identified by [id].
     *
     * Must be called before the instance is frozen.
     *
     * @param defaultValue Initial/default value used by the implementation.
     */
    inline fun <reified T : Any> createSyncValue(
        id: String,
        defaultValue: T,
        ttl: Duration = SyncValue.DEFAULT_TTL,
    ): SyncValue<T> = createSyncValue(id, json.serializersModule.serializer(), defaultValue, ttl)

    /**
     * Creates a new [SyncValue] instance identified by [id].
     *
     * Must be called before the instance is frozen.
     *
     * @param serializer Serializer used for the value.
     * @param defaultValue Initial/default value used by the implementation.
     */
    fun <T : Any> createSyncValue(
        id: String,
        serializer: KSerializer<T>,
        defaultValue: T,
        ttl: Duration = SyncValue.DEFAULT_TTL,
    ): SyncValue<T> {
        return createSyncStructure {
            RedisComponentProvider.instance.createSyncValue(id, serializer, defaultValue, ttl, this)
        }
    }

    /**
     * Creates a [SyncValue] encoded directly with [codec]. The codec is used for the initial
     * snapshot, updates, stream replication, resynchronization, and reconnect reloads.
     */
    fun <T : Any> createSyncValue(
        id: String,
        codec: RedisCodec<T>,
        defaultValue: T,
        ttl: Duration = SyncValue.DEFAULT_TTL,
    ): SyncValue<T> {
        return createSyncStructure {
            RedisComponentProvider.instance.createSyncValue(id, codec, defaultValue, ttl, this)
        }
    }

    /**
     * Creates a new [SyncMap] instance identified by [id].
     *
     * Must be called before the instance is frozen.
     */
    inline fun <reified K : Any, reified V : Any> createSyncMap(
        id: String,
        ttl: Duration = SyncMap.DEFAULT_TTL,
    ): SyncMap<K, V> {
        return createSyncMap(
            id,
            json.serializersModule.serializer(),
            json.serializersModule.serializer(),
            ttl,
        )
    }

    /**
     * Creates a new [SyncMap] instance identified by [id].
     *
     * Must be called before the instance is frozen.
     *
     * @param keySerializer Serializer used for keys.
     * @param valueSerializer Serializer used for values.
     */
    fun <K : Any, V : Any> createSyncMap(
        id: String,
        keySerializer: KSerializer<K>,
        valueSerializer: KSerializer<V>,
        ttl: Duration = SyncMap.DEFAULT_TTL,
    ): SyncMap<K, V> {
        return createSyncStructure {
            RedisComponentProvider.instance.createSyncMap(
                id,
                keySerializer,
                valueSerializer,
                ttl,
                this,
            )
        }
    }

    /**
     * Creates a [SyncMap] with independently encoded keys and values.
     *
     * Both codecs are used throughout snapshots, Redis hashes, stream changes, resynchronization,
     * and reconnect reloads. Every client using the same [id] must use matching codec identities.
     */
    fun <K : Any, V : Any> createSyncMap(
        id: String,
        keyCodec: RedisCodec<K>,
        valueCodec: RedisCodec<V>,
        ttl: Duration = SyncMap.DEFAULT_TTL,
    ): SyncMap<K, V> {
        return createSyncStructure {
            RedisComponentProvider.instance.createSyncMap(id, keyCodec, valueCodec, ttl, this)
        }
    }

    /**
     * Creates a new instance of a synchronization structure using the provided creator function.
     * Ensures that the Redis client is not frozen before creating the synchronization structure.
     * The created structure is added to the internal list of sync structures managed by the Redis
     * API.
     *
     * @param creator A factory function responsible for creating a specific type of synchronization
     * structure.
     * @return The newly created synchronization structure of type [S].
     * @throws IllegalStateException if the Redis client is frozen when attempting to create the
     * structure.
     */
    private inline fun <S : SyncStructure<*>> createSyncStructure(creator: () -> S): S {
        check(!isFrozen()) { "Redis client must not be frozen to create sync structures" }

        return register(creator())
    }

    private fun <C : Any> register(component: C): C {
        check(component is ManagedRedisComponent) {
            "${component::class.qualifiedName} is no managed Redis component"
        }

        components.put(component, Unit)

        return component
    }

    /**
     * Creates a [SimpleRedisCache] for the given [namespace] using a serializer derived from `V`.
     *
     * Must be called before the instance is frozen.
     *
     * @param namespace Prefix placed before each Redis key. It is used verbatim, so two namespaces
     * that differ in any character address different keys. It must not be blank or contain `{`,
     * `}` or NUL.
     * @param ttl Time-to-live for cache entries.
     * @param negativeTtl How long a `null` loader result is remembered, or `null` to remember none.
     * @param keyToString Function that converts a key of type `K` to its string representation.
     */
    inline fun <K : Any, reified V : Any> createSimpleRedisCache(
        namespace: String,
        ttl: Duration,
        negativeTtl: Duration?,
        noinline keyToString: (K) -> String = { it.toString() },
    ): SimpleRedisCache<K, V> {
        return createSimpleRedisCache(
            namespace = namespace,
            serializer = json.serializersModule.serializer(),
            ttl = ttl,
            negativeTtl = negativeTtl,
            keyToString = keyToString,
        )
    }

    /**
     * Creates a [SimpleRedisCache] for the given [namespace] using the provided [serializer].
     *
     * Must be called before the instance is frozen.
     *
     * @param namespace Prefix placed before each Redis key. It is used verbatim, so two namespaces
     * that differ in any character address different keys. It must not be blank or contain `{`,
     * `}` or NUL.
     * @param serializer Serializer used for cache values.
     * @param ttl Time-to-live for cache entries.
     * @param negativeTtl How long a `null` loader result is remembered, or `null` to remember none.
     * @param keyToString Function that converts a key of type `K` to its string representation.
     * @throws IllegalStateException if the API is already frozen
     */
    fun <K : Any, V : Any> createSimpleRedisCache(
        namespace: String,
        serializer: KSerializer<V>,
        ttl: Duration,
        negativeTtl: Duration?,
        keyToString: (K) -> String = { it.toString() },
    ): SimpleRedisCache<K, V> {
        check(!isFrozen()) { "Redis client must not be frozen to create simple caches" }

        val cache = RedisComponentProvider.instance.createSimpleRedisCache(
            namespace = namespace,
            serializer = serializer,
            ttl = ttl,
            negativeTtl = negativeTtl,
            keyToString = keyToString,
            redisApi = this,
        )

        return register(cache)
    }

    /**
     * Creates a [SimpleSetRedisCache] for the given [namespace] using a serializer derived from
     * `T`.
     *
     * Must be called before the instance is frozen.
     *
     * @param namespace Prefix placed before each Redis key. It is used verbatim, so two namespaces
     * that differ in any character address different keys. It must not be blank or contain `{`,
     * `}` or NUL.
     * @param ttl Time-to-live for cache entries.
     * @param negativeTtl How long a `null` result of an index lookup is remembered, or `null` to
     * remember none.
     * @param idOf Function that extracts a stable identifier for elements.
     * @param indexes Optional index configuration for the set cache.
     */
    inline fun <reified T : Any> createSimpleSetRedisCache(
        namespace: String,
        ttl: Duration,
        negativeTtl: Duration?,
        noinline idOf: (T) -> String,
        indexes: RedisSetIndexes<T> = RedisSetIndexes.empty(),
    ): SimpleSetRedisCache<T> {
        return createSimpleSetRedisCache(
            namespace = namespace,
            serializer = json.serializersModule.serializer(),
            ttl = ttl,
            negativeTtl = negativeTtl,
            idOf = idOf,
            indexes = indexes,
        )
    }

    /**
     * Creates a [SimpleSetRedisCache] for the given [namespace] using the provided [serializer].
     *
     * Must be called before the instance is frozen.
     *
     * @param namespace Prefix placed before each Redis key. It is used verbatim, so two namespaces
     * that differ in any character address different keys. It must not be blank or contain `{`,
     * `}` or NUL.
     * @param serializer Serializer used for elements.
     * @param ttl Time-to-live for cache entries.
     * @param negativeTtl How long a `null` result of an index lookup is remembered, or `null` to
     * remember none.
     * @param idOf Function that extracts a stable identifier for elements.
     * @param indexes Optional index configuration for the set cache.
     * @throws IllegalStateException if the API is already frozen
     */
    fun <T : Any> createSimpleSetRedisCache(
        namespace: String,
        serializer: KSerializer<T>,
        ttl: Duration,
        negativeTtl: Duration?,
        idOf: (T) -> String,
        indexes: RedisSetIndexes<T> = RedisSetIndexes.empty(),
    ): SimpleSetRedisCache<T> {
        check(!isFrozen()) { "Redis client must not be frozen to create simple caches" }

        val cache = RedisComponentProvider.instance.createSimpleSetRedisCache(
            namespace = namespace,
            serializer = serializer,
            ttl = ttl,
            negativeTtl = negativeTtl,
            idOf = idOf,
            indexes = indexes,
            redisApi = this,
        )

        return register(cache)
    }
}
