package dev.slne.surf.api.redis

import dev.slne.surf.api.spring.context.PluginDescriptor
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.support.GenericApplicationContext
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Checks when [RedisContextContributor] installs [RedisPlatform]: for the application that a
 * context hosts which holds surf-api's components itself, whether or not it has a parent, and for
 * no plugin context.
 */
class RedisPlatformInstallationTest {

    @TempDir
    lateinit var dataDirectory: Path

    private val parentContext = GenericApplicationContext().apply { refresh() }
    private val rootContext = hostingContext()
    private val adoptedContext = hostingContext()
    private val pluginContext = AnnotationConfigApplicationContext()

    init {
        adoptedContext.parent = parentContext
        pluginContext.parent = parentContext
    }

    @AfterEach
    fun closeContexts() {
        pluginContext.close()
        adoptedContext.close()
        rootContext.close()
        parentContext.close()
    }

    @Test
    fun `a root context installs the data directory and name of its application`() {
        RedisContextContributor().contribute(rootContext, application(dataDirectory))

        assertEquals(dataDirectory, RedisPlatform.dataDirectory)
        assertEquals("demo", RedisPlatform.pluginNameOf(String::class.java))
    }

    @Test
    fun `an adopted context with a parent installs the data directory of its application`() {
        RedisContextContributor().contribute(adoptedContext, application(dataDirectory))

        assertEquals(dataDirectory, RedisPlatform.dataDirectory)
        assertEquals("demo", RedisPlatform.pluginNameOf(String::class.java))
    }

    @Test
    fun `a root context rejects an application without a data directory`() {
        val failure = assertFailsWith<IllegalStateException> {
            RedisContextContributor().contribute(rootContext, application(dataDirectory = null))
        }

        assertEquals(
            "Application 'demo' has no data directory for the Redis configuration",
            failure.message,
        )
    }

    @Test
    fun `a plugin context leaves the installed platform alone`() {
        val platformDirectory = dataDirectory.resolve("platform")
        RedisPlatform.install(platformDirectory)

        RedisContextContributor().contribute(
            pluginContext,
            application(dataDirectory.resolve("plugin")),
        )

        assertEquals(platformDirectory, RedisPlatform.dataDirectory)
    }

    private fun hostingContext(): AnnotationConfigApplicationContext {
        val context = AnnotationConfigApplicationContext()
        context.registerBeanDefinition(
            RedisContextContributor::class.java.name,
            RootBeanDefinition(RedisContextContributor::class.java),
        )

        return context
    }

    private fun application(dataDirectory: Path?): PluginDescriptor {
        return PluginDescriptor(
            name = "demo",
            classLoader = javaClass.classLoader,
            source = null,
            basePackages = listOf("dev.slne.surf.api.redis.none"),
            dataDirectory = dataDirectory,
        )
    }
}
