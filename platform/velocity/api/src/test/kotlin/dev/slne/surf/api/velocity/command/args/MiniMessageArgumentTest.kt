package dev.slne.surf.api.velocity.command.args

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.arguments.StringArgumentType.StringType
import com.mojang.brigadier.builder.LiteralArgumentBuilder.literal
import com.mojang.brigadier.builder.RequiredArgumentBuilder.argument
import com.velocitypowered.api.command.CommandSource
import dev.jorel.commandapi.arguments.CommandAPIArgumentType
import dev.jorel.commandapi.executors.CommandArguments
import dev.slne.surf.api.messages.minimessage.stylingOnlyMiniMessage
import io.mockk.mockk
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentIteratorType
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MiniMessageArgumentTest {
    @Test
    fun `a default argument reads one quotable text token`() {
        val argument = MiniMessageArgument("message")
        val rawType = argument.rawType as StringArgumentType

        assertEquals(StringType.QUOTABLE_PHRASE, rawType.type)
        assertEquals(CommandAPIArgumentType.PRIMITIVE_TEXT, argument.argumentType)
    }

    @Test
    fun `a greedy argument reads the rest of the command line`() {
        val argument = MiniMessageArgument("message", greedy = true)
        val rawType = argument.rawType as StringArgumentType

        assertEquals(StringType.GREEDY_PHRASE, rawType.type)
        assertEquals(CommandAPIArgumentType.PRIMITIVE_GREEDY_STRING, argument.argumentType)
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
        val source = mockk<CommandSource>()
        val dispatcher = CommandDispatcher<CommandSource>()
        dispatcher.register(
            literal<CommandSource>("t").then(
                argument("message", StringArgumentType.greedyString()),
            ),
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
