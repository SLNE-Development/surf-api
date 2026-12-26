package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.paper.placeholder.Placeholder
import dev.slne.surf.api.paper.placeholder.PlaceholderExpansion
import io.mockk.every
import io.mockk.spyk
import io.mockk.verify
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.OfflinePlayer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaceholderApiHookTest {

    private val expansion = PlaceholderApiExpansion(define(Placeholders()))

    @Test
    fun `components reach PlaceholderAPI as legacy section text`() {
        assertEquals("§chi", expansion.onRequest(null, "rich"))
    }

    @Test
    fun `unresolved placeholders stay unresolved`() {
        assertNull(expansion.onRequest(null, "nothing"))
        assertNull(expansion.onRequest(null, "missing"))
    }

    @Test
    fun `identifier, author and version are the definition's`() {
        assertEquals("papi", expansion.identifier)
        assertEquals("author", expansion.author)
        assertEquals("1.0", expansion.version)
    }

    @Test
    fun `detach unregisters the registered expansion`() {
        var registered: PlaceholderApiExpansion? = null
        val expansion = spyExpansion { registered }
        registered = expansion

        expansion.detach()

        verify(exactly = 1) { expansion.unregister() }
    }

    @Test
    fun `detach leaves the identifier to an equal expansion that replaced this one`() {
        val replacement = PlaceholderApiExpansion(define(Placeholders()))
        val replaced = spyExpansion { replacement }

        replaced.detach()

        verify(exactly = 0) { replaced.unregister() }
    }

    @Test
    fun `an enabled PlaceholderAPI holds the expansion until it is detached`() {
        val provider = RecordingProvider()
        val holder = holder(provider) { true }

        holder.attach()
        holder.detach()

        assertEquals(listOf("attach papi", "detach papi"), provider.events)
    }

    @Test
    fun `detach leaves a disabled PlaceholderAPI alone`() {
        val provider = RecordingProvider()
        var isEnabled = true
        val holder = holder(provider) { isEnabled }
        holder.attach()
        isEnabled = false

        holder.detach()

        assertEquals(listOf("attach papi"), provider.events)
    }

    @Test
    fun `attach creates no expansion while PlaceholderAPI is disabled`() {
        var createdExpansions = 0
        val holder = PlaceholderApiHolder(
            createExpansion = {
                createdExpansions++
                RecordingProvider().create(define(Placeholders()))
            },
            isProviderEnabled = { false },
        )

        holder.attach()
        holder.detach()

        assertEquals(0, createdExpansions)
    }

    private fun holder(
        provider: RecordingProvider,
        isProviderEnabled: () -> Boolean,
    ): PlaceholderApiHolder {
        return PlaceholderApiHolder(
            createExpansion = { provider.create(define(Placeholders())) },
            isProviderEnabled = isProviderEnabled,
        )
    }

    private fun spyExpansion(registered: () -> PlaceholderApiExpansion?): PlaceholderApiExpansion {
        val expansion = PlaceholderApiExpansion(define(Placeholders())) { registered() }

        return spyk(expansion) {
            every { unregister() } returns true
        }
    }

    private fun define(bean: Any): ExpansionDefinition {
        return PlaceholderExpansionBeans.define(
            bean = bean,
            annotation = bean.javaClass.getAnnotation(PlaceholderExpansion::class.java),
            defaultAuthor = "author",
            defaultVersion = "1.0",
            instanceOf = { error("No placeholder classes expected") },
        )
    }

    @PlaceholderExpansion("papi")
    class Placeholders {

        @Placeholder("rich")
        fun rich(player: OfflinePlayer?): Component {
            return Component.text("hi", NamedTextColor.RED)
                .clickEvent(ClickEvent.runCommand("/hi"))
        }

        @Placeholder("nothing")
        fun nothing(player: OfflinePlayer?): Component? = null
    }
}
