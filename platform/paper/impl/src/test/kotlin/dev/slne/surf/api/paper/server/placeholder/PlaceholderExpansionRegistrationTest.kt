@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.paper.server.placeholder.fixture.ambiguous.AmbiguousExpansion
import dev.slne.surf.api.paper.server.placeholder.fixture.duplicate.FirstExpansion
import dev.slne.surf.api.paper.server.placeholder.fixture.registration.BeanPlaceholders
import dev.slne.surf.api.paper.server.placeholder.fixture.registration.PlainPlaceholders
import dev.slne.surf.api.paper.server.placeholder.fixture.registration.RegisteredExpansion
import io.mockk.every
import io.mockk.mockk
import io.papermc.paper.plugin.configuration.PluginMeta
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.text.Component
import org.bukkit.plugin.Plugin
import org.springframework.beans.factory.NoUniqueBeanDefinitionException
import org.springframework.beans.factory.getBean
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.test.*

class PlaceholderExpansionRegistrationTest {

    private val provider = RecordingProvider()
    private val hook = SurfPlaceholderHookImpl(listOf(provider))
    private val plugin = mockk<Plugin> {
        every { pluginMeta } returns mockk<PluginMeta> {
            every { authors } returns listOf("first", "second")
            every { version } returns "3.0"
        }
    }

    @Test
    fun `expansion beans of a context are registered with their placeholder classes`() = runTest {
        pluginContext(RegisteredExpansion::class.java.packageName).use { context ->
            val registration = PlaceholderExpansionRegistration()

            PlaceholderExpansionBeans.register(context, plugin, hook, registration)
            hook.onEnable()

            val definition = registration.definitions.single()
            val beanId = context.getBean<BeanPlaceholders>().id
            fun resolved(name: String): Component? = definition.resolve(null, name)
            assertEquals("registered", definition.identifier)
            assertEquals("first, second", definition.author)
            assertEquals("3.0", definition.version)
            assertSame(context.getBean<RegisteredExpansion>(), definition.owner)
            assertEquals(Component.text("own"), resolved("own"))
            assertEquals(Component.text(beanId), resolved("bean"))
            assertEquals(Component.text("plain:$beanId"), resolved("plain"))
            assertEquals(Component.text("object"), resolved("object"))
            assertEquals(listOf("attach registered"), provider.events)
        }
    }

    @Test
    fun `only placeholder instances created for the registration are destroyed`() {
        pluginContext(RegisteredExpansion::class.java.packageName).use { context ->
            val registration = PlaceholderExpansionRegistration()
            PlaceholderExpansionBeans.register(context, plugin, hook, registration)
            val created = registration.createdInstances.single()

            PlaceholderExpansionBeans.destroyCreatedInstances(context.beanFactory, registration)

            assertIs<PlainPlaceholders>(created)
            assertTrue(created.isDestroyed)
            assertTrue(registration.createdInstances.isEmpty())
        }
    }

    @Test
    fun `a placeholder class matching several beans fails the registration`() {
        pluginContext(AmbiguousExpansion::class.java.packageName).use { context ->
            val registration = PlaceholderExpansionRegistration()

            assertFailsWith<NoUniqueBeanDefinitionException> {
                PlaceholderExpansionBeans.register(context, plugin, hook, registration)
            }
            assertTrue(registration.definitions.isEmpty())
            assertTrue(registration.createdInstances.isEmpty())
        }
    }

    @Test
    fun `a taken identifier leaves the earlier registrations to unregister`() {
        pluginContext(FirstExpansion::class.java.packageName).use { context ->
            val registration = PlaceholderExpansionRegistration()

            assertFailsWith<IllegalArgumentException> {
                PlaceholderExpansionBeans.register(context, plugin, hook, registration)
            }
            assertEquals(1, registration.definitions.size)

            PlaceholderExpansionBeans.unregister(hook, registration)
            hook.register(
                ExpansionDefinition(
                    identifier = "same",
                    author = "author",
                    version = "1.0",
                    declared = emptyList(),
                    fallback = { _, _ -> null },
                    owner = Any(),
                ),
            )
        }
    }

    private fun pluginContext(basePackage: String): AnnotationConfigApplicationContext {
        val context = AnnotationConfigApplicationContext()
        context.scan(basePackage)
        context.refresh()

        return context
    }
}
