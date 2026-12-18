package dev.slne.surf.redis.repro

import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.redis.*
import dev.slne.surf.redis.internal.RedissonConfigDetails
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.modules.EmptySerializersModule
import org.redisson.client.codec.StringCodec
import org.redisson.config.Config
import org.redisson.config.Protocol
import org.redisson.misc.RedisURI
import org.springframework.context.ApplicationContext
import org.testcontainers.containers.GenericContainer
import java.nio.file.Path
import java.util.*
import kotlin.io.path.createTempDirectory

/**
 * Test harness of the FR reproduction tests: one Redis container per JVM and a root context that
 * hands surf-redis its process-wide components.
 *
 * The provider delegates to the production [RedisComponentProviderImpl] and only replaces the
 * Redisson configuration, which reads a config file through the root config beans. Its
 * [ReproComponentProvider.clientId] is settable so that one JVM can host several nodes; the origin
 * of a sync structure or cache is captured when it is constructed.
 */
internal object ReproRedis {

    private const val REDIS_PORT = 6379

    val container: GenericContainer<*> by lazy {
        GenericContainer("redis:7.4-alpine")
            .withExposedPorts(REDIS_PORT)
            .also { it.start() }
    }

    val provider: ReproComponentProvider by lazy {
        val instance = ReproRedisInstance()
        val provider = ReproComponentProvider(RedisComponentProviderImpl())

        val root = mockk<ApplicationContext>()
        every { root.getBean(RedisComponentProvider::class.java) } returns provider
        every { root.getBean(RedisInstance::class.java) } returns instance
        SurfContexts.install(root)

        provider
    }

    val redisUri: RedisURI
        get() = RedisURI("redis://${container.host}:${container.getMappedPort(REDIS_PORT)}")

    fun uniqueId(prefix: String): String = "$prefix-${UUID.randomUUID().toString().take(8)}"

    class Nodes : AutoCloseable {
        private val apis = ArrayList<OwnedRedisApi>()

        /**
         * Creates a [RedisApi] whose structures and caches built by [configure] carry [clientId] as
         * their origin, then connects it.
         */
        fun connect(
            pluginName: String,
            clientId: String = ReproRedis.provider.defaultClientId,
            configure: RedisApi.() -> Unit,
        ): RedisApi {
            val provider = ReproRedis.provider
            val api = RedisApi.create(ReproRedis.redisUri, pluginName, EmptySerializersModule())
            apis += api

            synchronized(provider) {
                provider.clientId = clientId

                try {
                    api.configure()
                } finally {
                    provider.clientId = provider.defaultClientId
                }
            }

            api.freezeAndConnect()

            return api
        }

        override fun close() {
            for (api in apis) {
                try {
                    api.disconnect()
                } catch (_: Throwable) {
                }
            }
        }
    }
}

internal class ReproRedisInstance : RedisInstance() {
    override val dataPath: Path = createTempDirectory("surf-redis-repro")

    override fun tryExtractPluginNameFromClass(clazz: Class<*>): String = "repro"
}

internal class ReproComponentProvider(
    private val delegate: RedisComponentProvider,
) : RedisComponentProvider by delegate {

    val defaultClientId: String = delegate.clientId

    @Volatile
    override var clientId: String = defaultClientId

    override fun createRedissonConfig(details: RedissonConfigDetails): Config {
        val uri = details.redisURI

        return Config()
            .setExecutor(redissonExecutorService)
            .setTransportMode(TransportInfo.instance.redissonTransportMode)
            .setEventLoopGroup(eventLoopGroup)
            .setProtocol(Protocol.RESP3)
            .apply {
                useSingleServer()
                    .setConnectionMinimumIdleSize(2)
                    .setConnectionPoolSize(8)
                    .setClientName("surf-redis-repro")
                    .setAddress("${uri.scheme}://${uri.host}:${uri.port}")
            }
    }
}

/**
 * Reads the raw string stored under [key], bypassing every sync structure.
 */
internal fun RedisApi.rawGet(key: String): String? {
    return redisson.getBucket<String>(key, StringCodec.INSTANCE).get()
}

/**
 * Reads the raw set stored under [key], bypassing every cache and sync structure.
 */
internal fun RedisApi.rawSet(key: String): Set<String> {
    return redisson.getSet<String>(key, StringCodec.INSTANCE).readAll()
}
