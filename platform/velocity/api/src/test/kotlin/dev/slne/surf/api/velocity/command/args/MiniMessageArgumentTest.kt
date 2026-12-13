package dev.slne.surf.api.velocity.command.args

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.arguments.StringArgumentType.StringType
import dev.jorel.commandapi.arguments.CommandAPIArgumentType
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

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
}
