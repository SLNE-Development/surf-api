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
import org.testcontainers.junit.jupiter.Testcontainers
import java.nio.file.Path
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
        SharedRedisContainer.writeConfig(dataDirectory)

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
}
