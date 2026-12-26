package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.paper.placeholder.ManualPlaceholder
import dev.slne.surf.api.paper.placeholder.ManualPlaceholderExpansion
import dev.slne.surf.api.paper.placeholder.Placeholder
import dev.slne.surf.api.paper.placeholder.PlaceholderExpansion
import io.github.miniplaceholders.api.Expansion
import io.github.miniplaceholders.api.MiniPlaceholders
import io.mockk.every
import io.mockk.mockk
import net.kyori.adventure.audience.ForwardingAudience
import net.kyori.adventure.pointer.Pointered
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import kotlin.test.*

class MiniPlaceholdersHookTest {

    private val player = mockk<Player>(relaxed = true)
    private val holder = MiniPlaceholdersExpansion(define(Placeholders()))

    @BeforeTest
    fun attach() {
        holder.attach()
    }

    @AfterTest
    fun detach() {
        holder.detach()
    }

    @Test
    fun `components reach MiniPlaceholders unchanged`() {
        assertEquals(RICH, parse("<mini_rich>", player))
        assertEquals(RICH, parse("<mini_rich>", player, MiniPlaceholders.audiencePlaceholders()))
        assertEquals(RICH, parse("<mini_rich>", null, MiniPlaceholders.globalPlaceholders()))
    }

    @Test
    fun `global placeholders are those that accept a missing player`() {
        val global = MiniPlaceholders.globalPlaceholders()

        assertEquals(Component.text("player:false"), parse("<mini_present>", null, global))
        assertEquals(Component.text("<mini_online>"), parse("<mini_online>", null, global))
    }

    @Test
    fun `a global placeholder reads the player from the target`() {
        assertEquals(Component.text("player:true"), parse("<mini_present>", player))
        assertEquals(
            Component.text("player:true"),
            parse("<mini_present>", player, MiniPlaceholders.globalPlaceholders()),
        )
    }

    @Test
    fun `an audience that forwards to one player is that player`() {
        val forwarding = mockk<ForwardingAudience.Single> {
            every { audience() } returns player
        }

        assertEquals(Component.text("player:true"), parse("<mini_present>", forwarding))
    }

    @Test
    fun `tag arguments are joined with underscores`() {
        assertEquals(Component.text("args:a_b"), parse("<mini_args:a:b>", player))
        assertEquals(Component.text("args:a_b"), parse("<mini_args:a_b>", player))
        assertEquals(Component.text("args:"), parse("<mini_args>", player))
    }

    @Test
    fun `every attempt sees all arguments`() {
        assertEquals(Component.text("args:a_b"), parse("<mini_second:a:b>", player))
    }

    @Test
    fun `manual placeholders receive the tag arguments`() {
        val manual = MiniPlaceholdersExpansion(
            ManualPlaceholderExpansion(
                identifier = "manual",
                placeholder = listOf(ListPlaceholder()),
                author = "author",
                version = "1.0",
            ).define(),
        )
        manual.attach()

        try {
            assertEquals(Component.text("[a_b, c]"), parse("<manual_list:a_b:c>", player))
            assertEquals(Component.text("<manual_list>"), parse("<manual_list>", null))
        } finally {
            manual.detach()
        }
    }

    @Test
    fun `a resolver kept past detach leaves the placeholders unresolved`() {
        val kept = MiniPlaceholders.audienceGlobalPlaceholders()

        holder.detach()

        assertNull(MiniPlaceholders.expansionByName("mini"))
        assertEquals(Component.text("<mini_rich>"), parse("<mini_rich>", player, kept))
        assertEquals(Component.text("<mini_rich>"), parse("<mini_rich>", null, kept))
    }

    @Test
    fun `a taken name is rejected and the owner keeps it`() {
        val second = MiniPlaceholdersExpansion(define(Placeholders()))

        assertFailsWith<IllegalStateException> { second.attach() }

        assertEquals(RICH, parse("<mini_rich>", player))
    }

    @Test
    fun `a name another plugin holds in another case is rejected`() {
        val foreign = Expansion.builder("Foreign").build()
        foreign.register()

        try {
            val second = MiniPlaceholdersExpansion(
                ManualPlaceholderExpansion(
                    identifier = "foreign",
                    placeholder = emptyList(),
                    author = "author",
                    version = "1.0",
                ).define(),
            )

            assertFailsWith<IllegalStateException> { second.attach() }
        } finally {
            foreign.unregister()
        }
    }

    @Test
    fun `detach leaves the name to an expansion that replaced this one`() {
        checkNotNull(MiniPlaceholders.expansionByName("mini")).unregister()
        val replacement = Expansion.builder("mini").build()
        replacement.register()

        try {
            holder.detach()

            assertSame(replacement, MiniPlaceholders.expansionByName("mini"))
        } finally {
            replacement.unregister()
        }
    }

    @Test
    fun `placeholder names with upper case letters are requested in any case`() {
        assertEquals(Component.text("ten"), parse("<mini_top-10>", player))
        assertEquals(Component.text("ten"), parse("<MINI_TOP-10>", player))
    }

    private fun parse(
        input: String,
        target: Pointered?,
        resolver: TagResolver = MiniPlaceholders.audienceGlobalPlaceholders(),
    ): Component {
        val miniMessage = MiniMessage.miniMessage()
        if (target == null) return miniMessage.deserialize(input, resolver)

        return miniMessage.deserialize(input, target, resolver)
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

    @PlaceholderExpansion("mini")
    class Placeholders {
        private var secondCalls = 0

        @Placeholder("rich")
        fun rich(player: OfflinePlayer?): Component = RICH

        @Placeholder("present")
        fun present(player: OfflinePlayer?): Component = Component.text("player:${player != null}")

        @Placeholder("online")
        fun online(player: Player): Component = Component.text("online")

        @Placeholder("args")
        fun args(player: OfflinePlayer?, args: String): Component = Component.text("args:$args")

        @Placeholder("Top-10")
        fun topTen(player: OfflinePlayer?): Component = Component.text("ten")

        @Placeholder("second")
        fun second(player: OfflinePlayer?, args: String): Component? {
            secondCalls++
            if (secondCalls == 1) return null

            return Component.text("args:$args")
        }
    }

    private class ListPlaceholder : ManualPlaceholder("list") {
        override fun parse(player: OfflinePlayer, args: List<String>): Component {
            return Component.text(args.toString())
        }
    }

    private companion object {
        val RICH = Component.text("rich", NamedTextColor.RED)
            .clickEvent(ClickEvent.runCommand("/rich"))
    }
}
