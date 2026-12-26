package dev.slne.surf.api.paper.util

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.papermc.paper.plugin.configuration.PluginMeta
import org.bukkit.plugin.java.JavaPlugin
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class CallingPluginTest {

    private val probe = CallingPluginProbe()
    private val resolvedClasses = ArrayList<Class<*>>()
    private val plugin = mockk<JavaPlugin>()

    @BeforeEach
    fun captureProvidingPlugin() {
        val meta = mockk<PluginMeta>()
        every { meta.authors } returns listOf("author")
        every { meta.version } returns "1.0"
        every { plugin.pluginMeta } returns meta
        every { plugin.name } returns "Probe"
        every { plugin.namespace() } returns "probe"

        mockkStatic(JavaPlugin::class)
        every { JavaPlugin.getProvidingPlugin(any()) } answers {
            resolvedClasses.add(firstArg())
            plugin
        }
    }

    @AfterEach
    fun release() {
        unmockkStatic(JavaPlugin::class)
    }

    @Test
    fun `getCallingPlugin without a depth resolves the immediate caller`() {
        probe.viaDefaultDepth()

        assertEquals(listOf<Class<*>>(CallingPluginProbe::class.java), resolvedClasses)
    }

    @Test
    fun `getCallingPlugin with depth zero resolves the immediate caller`() {
        probe.viaDepthZero()

        assertEquals(listOf<Class<*>>(CallingPluginProbe::class.java), resolvedClasses)
    }

    @Test
    fun `getCallingPlugin with depth one resolves the caller of the immediate caller`() {
        CallingPluginCaller().depthOne()

        assertEquals(listOf<Class<*>>(CallingPluginCaller::class.java), resolvedClasses)
    }

    @Test
    fun `namespacedKey resolves the plugin of its caller`() {
        probe.viaNamespacedKey()

        assertEquals(listOf<Class<*>>(CallingPluginProbe::class.java), resolvedClasses)
    }

    @Test
    fun `ManualPlaceholderExpansion defaults resolve the constructing plugin`() {
        probe.viaExpansion()

        assertEquals(
            listOf<Class<*>>(CallingPluginProbe::class.java, CallingPluginProbe::class.java),
            resolvedClasses,
        )
    }

    @Test
    fun `ManualPlaceholderExpansion defaults resolve the plugin of a subclass`() {
        probe.viaExpansionSubclass()

        val subclass = Class.forName("${CallingPluginProbe::class.java.name}\$ProbeExpansion")
        assertEquals(listOf<Class<*>>(subclass, subclass), resolvedClasses)
    }
}
