package dev.slne.surf.api.paper.command.args

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder.literal
import com.mojang.brigadier.builder.RequiredArgumentBuilder.argument
import dev.jorel.commandapi.CommandAPIBukkit
import dev.jorel.commandapi.commandsenders.BukkitCommandSender
import dev.jorel.commandapi.executors.CommandArguments
import dev.slne.surf.api.messages.minimessage.stylingOnlyMiniMessage
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentIteratorType
import org.bukkit.command.CommandSender
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MiniMessageArgumentTest {
    private val source = Any()

    @BeforeEach
    fun installPlatform() {
        val bukkitSender = mockk<BukkitCommandSender<CommandSender>>()
        val platform = mockk<CommandAPIBukkit<Any>>()
        every { bukkitSender.source } returns mockk()
        every { platform.getCommandSenderFromCommandSource(source) } returns bukkitSender
        mockkStatic(CommandAPIBukkit::class)
        every { CommandAPIBukkit.get<Any>() } returns platform
    }

    @AfterEach
    fun uninstallPlatform() {
        unmockkStatic(CommandAPIBukkit::class)
    }

    @Test
    fun `the default parser resolves click tags`() {
        val argument = MiniMessageArgument("message", greedy = true)

        assertTrue(hasClickEvent(parse(argument, CLICK_INPUT)))
    }

    @Test
    fun `the styling preset leaves click tags as literal text`() {
        val argument = MiniMessageArgument(
            nodeName = "message",
            greedy = true,
            parser = stylingOnlyMiniMessage,
        )

        assertFalse(hasClickEvent(parse(argument, CLICK_INPUT)))
    }

    private fun parse(miniMessageArgument: MiniMessageArgument, input: String): Component {
        val dispatcher = CommandDispatcher<Any>()
        dispatcher.register(
            literal<Any>("t").then(argument("message", StringArgumentType.greedyString())),
        )

        val line = "t $input"
        val context = dispatcher.parse(line, source).context.build(line)
        val previousArgs = CommandArguments(arrayOf(), emptyMap(), arrayOf(), emptyMap(), "/t")

        return miniMessageArgument.parseArgument(context, "message", previousArgs)
    }

    private fun hasClickEvent(component: Component): Boolean {
        return component.iterable(ComponentIteratorType.DEPTH_FIRST)
            .any { part -> part.clickEvent() != null }
    }

    private companion object {
        const val CLICK_INPUT = "<click:run_command:/op me>x</click>"
    }
}
