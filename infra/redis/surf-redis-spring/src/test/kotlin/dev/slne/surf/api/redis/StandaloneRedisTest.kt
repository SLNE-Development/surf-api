package dev.slne.surf.api.redis

import dev.slne.redisfixture.consumer.RedisConsumer
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.standalone.StandaloneApplication
import dev.slne.surf.api.standalone.SurfApiStandaloneBootstrap
import dev.slne.surf.redis.RedisApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.getBean
import org.testcontainers.containers.GenericContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Checks that a standalone application with the Redis integration on its class path receives a
 * connected [RedisApi] in surf-api's root context.
 *
 * The configuration is `redis/config.yml` in the application's data directory.
 */
@Testcontainers(disabledWithoutDocker = true)
class StandaloneRedisTest {

    @TempDir
    lateinit var dataDirectory: Path

    @AfterEach
    fun shutDown() = runTest {
        SurfApiStandaloneBootstrap.shutdown()
    }

    @Test
    fun `a standalone application receives a connected RedisApi`() = runTest {
        startApplication()

        val consumer = SurfContexts.root.getBean<RedisConsumer>()

        assertSame(SurfContexts.root.getBean<RedisApi>(), consumer.redis)
        assertTrue(consumer.redis.isConnected())
    }

    @Test
    fun `shutdown disconnects the RedisApi before the Redis networking stops`() = runTest {
        startApplication()
        val consumer = SurfContexts.root.getBean<RedisConsumer>()

        SurfApiStandaloneBootstrap.shutdown()

        assertEquals(false, consumer.isConnectedOnDestroy)
    }

    private suspend fun startApplication() {
        writeRedisConfig()

        SurfApiStandaloneBootstrap.bootstrap(
            StandaloneApplication(
                name = "standalone-redis",
                basePackages = listOf("dev.slne.redisfixture.consumer"),
                classLoader = RedisConsumer::class.java.classLoader,
                dataDirectory = dataDirectory,
            ),
        )
        SurfApiStandaloneBootstrap.enable(registerShutdownHook = false)
    }

    private fun writeRedisConfig() {
        val folder = dataDirectory.resolve("redis").createDirectories()
        folder.resolve("config.yml").writeText(
            "host: ${redis.host}\nport: ${redis.getMappedPort(REDIS_PORT)}\n",
        )
    }

    companion object {
        private const val REDIS_PORT = 6379

        @Container
        @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine")
            .withExposedPorts(REDIS_PORT)
    }
}
