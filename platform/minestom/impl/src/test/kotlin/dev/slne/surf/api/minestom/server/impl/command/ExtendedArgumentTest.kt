package dev.slne.surf.api.minestom.server.impl.command

import dev.slne.surf.api.minestom.command.argument.CustomArgument
import dev.slne.surf.api.minestom.command.argument.IntegerArgument
import dev.slne.surf.api.minestom.command.argument.ListArgument
import dev.slne.surf.api.minestom.command.argument.StringArgument
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@EnvTest
class ExtendedArgumentTest {

    @Test
    fun `a subclass of CustomArgument parses through its base`(env: Env) {
        val sender = env.process().command().consoleSender
        val percent = PercentArgument("percent").toDefinition()

        assertEquals(0.5, percent.read(sender, "50"))
    }

    @Test
    fun `a subclass of ListArgument parses its elements`(env: Env) {
        val sender = env.process().command().consoleSender
        val words = WordsArgument("words").toDefinition()

        assertEquals(listOf("a", "b"), words.read(sender, "a, b"))
    }

    private class PercentArgument(nodeName: String) : CustomArgument<Double, Int>(
        base = IntegerArgument(nodeName, min = 0, max = 100),
        parser = { info -> info.currentInput / 100.0 },
    )

    private class WordsArgument(nodeName: String) : ListArgument<String>(
        nodeName = nodeName,
        element = StringArgument("word"),
    )
}
