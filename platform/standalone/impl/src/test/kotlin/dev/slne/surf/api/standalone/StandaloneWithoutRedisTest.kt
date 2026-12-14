package dev.slne.surf.api.standalone

import dev.slne.standalone.fixture.ApplicationService
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.spring.context.ContextContributor
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.*
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Checks that a standalone application without the Redis opt-in gets nothing of the Redis
 * integration: the opt-in is a dependency on `surf-api-redis-spring`, which this module's test
 * class path does not hold.
 */
class StandaloneWithoutRedisTest {

    @TempDir
    lateinit var dataDirectory: Path

    @AfterTest
    fun shutDown() = runTest {
        SurfApiStandaloneBootstrap.shutdown()
    }

    @Test
    fun `no Redis context contributor is listed`() {
        val contributors = ServiceLoader.load(ContextContributor::class.java)
            .map { contributor -> contributor.javaClass.name }
            .filter { name -> name.contains(REDIS, ignoreCase = true) }

        assertEquals(emptyList(), contributors)
    }

    @Test
    fun `the root context of an application holds no Redis bean`() = runTest {
        SurfApiStandaloneBootstrap.bootstrap(
            StandaloneApplication(
                name = "without-redis",
                basePackages = listOf("dev.slne.standalone.fixture"),
                classLoader = ApplicationService::class.java.classLoader,
                dataDirectory = dataDirectory,
            ),
        )

        val redisBeans = SurfContexts.root.beanDefinitionNames
            .filter { name -> name.contains(REDIS, ignoreCase = true) }

        assertEquals(emptyList(), redisBeans)
    }

    private companion object {
        const val REDIS = "redis"
    }
}
