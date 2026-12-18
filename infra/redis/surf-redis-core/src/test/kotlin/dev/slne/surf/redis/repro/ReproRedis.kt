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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Test harness of the FR reproduction tests: one Redis container per JVM and a root context that
 * hands surf-redis its process-wide components.
 *
 * The provider delegates to the production [RedisComponentProviderImpl] and only replaces the
 * Redisson configuration, which reads a config file through the root config beans. Every
 * [RedisApi] created through [Nodes] acts as a node of its own, because each sync structure and
 * cache draws its own origin.
 */
internal object ReproRedis {

    private const val REDIS_PORT = 6379

    val container: GenericContainer<*> by lazy {
        GenericContainer("redis:7.4-alpine")
            .withExposedPorts(REDIS_PORT)
            .also { it.start() }
    }

    init {
        val provider = ReproComponentProvider(RedisComponentProviderImpl())

        val root = mockk<ApplicationContext>()
        every { root.getBean(RedisComponentProvider::class.java) } returns provider
        every { root.getBean(RedisInstance::class.java) } returns ReproRedisInstance()
        SurfContexts.install(root)
    }

    val redisUri: RedisURI
        get() = RedisURI("redis://${container.host}:${container.getMappedPort(REDIS_PORT)}")

    fun uniqueId(prefix: String): String = "$prefix-${UUID.randomUUID().toString().take(8)}"

    class Nodes : AutoCloseable {
        private val apis = ArrayList<OwnedRedisApi>()

        /**
         * Creates a [RedisApi], builds its structures and caches with [configure], and connects it.
         */
        fun connect(pluginName: String, configure: RedisApi.() -> Unit): RedisApi {
            val api = RedisApi.create(ReproRedis.redisUri, pluginName, EmptySerializersModule())
            apis += api

            api.configure()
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

/**
 * Polls [condition] until it holds or [timeout] elapses.
 *
 * @return whether the condition held
 */
internal fun awaitCondition(timeout: Duration = 4.seconds, condition: () -> Boolean): Boolean {
    val deadline = System.nanoTime() + timeout.inWholeNanoseconds

    while (System.nanoTime() < deadline) {
        if (condition()) return true

        Thread.sleep(50)
    }

    return condition()
}
