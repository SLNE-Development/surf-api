package dev.slne.surf.api.minestom.server.impl.command.parser

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import dev.slne.surf.api.minestom.command.argument.*
import net.minestom.server.command.CommandSender
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Tests that an argument wrapping another delegates suggestions to it; otherwise the inner
 * argument's suggestions are unreachable.
 */
@EnvTest
class CompositeSuggestionTest {
    private enum class Mode {
        LOW,
        HIGH
    }

    private val context = CommandDispatcher<Any>().parse("", Any()).context.build("")

    private fun suggest(
        type: com.mojang.brigadier.arguments.ArgumentType<*>,
        typed: String,
        suggestionContext: CommandContext<*> = context,
    ) = type.listSuggestions(suggestionContext, SuggestionsBuilder(typed, 0)).join()

    @Test
    fun `a custom argument offers what its base offers`(env: Env) {
        val parser = CustomArgument(MultiLiteralArgument("side", "left", "right")) { info ->
            info.currentInput.uppercase()
        }.toDefinition().rawType

        assertEquals(listOf("left"), suggest(parser, "le").list.map { it.text })
    }

    @Test
    fun `a list argument completes the element being typed and replaces only it`(env: Env) {
        val parser = ListArgument(
            "modes",
            EnumArgument("mode", Mode.entries),
        ).toDefinition().rawType

        val suggestions = suggest(parser, "low,HI")

        assertEquals(listOf("high"), suggestions.list.map { it.text })
        assertEquals(4, suggestions.range.start)
        assertEquals(6, suggestions.range.end)
    }

    @Test
    fun `an entity argument offers the selectors it accepts`(env: Env) {
        val consoleContext = CommandDispatcher<CommandSender>()
            .parse("", env.process().command().consoleSender)
            .context
            .build("")
        val singleParser = PlayerArgument("target").toDefinition().rawType
        val multipleParser = PlayersArgument("targets").toDefinition().rawType
        val single = suggest(singleParser, "@", consoleContext)
        val multiple = suggest(multipleParser, "@", consoleContext)

        assertEquals(setOf("@p", "@r", "@s"), single.list.map { it.text }.toSet())
        assertEquals(setOf("@a", "@p", "@r", "@s"), multiple.list.map { it.text }.toSet())
    }
}
