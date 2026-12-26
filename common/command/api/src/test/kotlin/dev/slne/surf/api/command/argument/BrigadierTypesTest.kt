package dev.slne.surf.api.command.argument

import kotlin.test.Test
import kotlin.test.assertEquals

class BrigadierTypesTest {

    private enum class Side { LEFT }

    @Test
    fun `no argument uses a type outside Brigadier`() {
        val arguments = listOf(
            word(),
            string(),
            greedyString(),
            boolean(),
            integer(),
            long(),
            float(),
            double(),
            choice("a"),
            enum<Side>(),
            list(word()),
            duration(),
            uuid(),
            integerRange(),
            doubleRange(),
            miniMessage(),
            miniMessage(greedy = true),
        )

        val packages = arguments.map { argument ->
            argument.syntax.createType().javaClass.packageName
        }

        assertEquals(setOf("com.mojang.brigadier.arguments"), packages.toSet())
    }
}
