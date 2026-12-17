package dev.slne.surf.api.minestom.server.impl.command

import com.mojang.brigadier.StringReader
import dev.slne.surf.api.messages.minimessage.stylingOnlyMiniMessage
import dev.slne.surf.api.minestom.command.args.MiniMessageArgument
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentIteratorType
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@EnvTest
class MiniMessageArgumentTest {
    @Test
    fun `the default parser resolves click tags`(env: Env) {
        val argument = MiniMessageArgument("message", greedy = true)

        assertTrue(hasClickEvent(parse(env, argument)))
    }

    @Test
    fun `the styling preset leaves click tags as literal text`(env: Env) {
        val argument = MiniMessageArgument(
            nodeName = "message",
            greedy = true,
            parser = stylingOnlyMiniMessage,
        )

        assertFalse(hasClickEvent(parse(env, argument)))
    }

    private fun parse(env: Env, argument: MiniMessageArgument): Component {
        val sender = env.process().command().consoleSender
        val definition = argument.toDefinition()

        return definition.rawType.parse(StringReader(CLICK_INPUT), sender) as Component
    }

    private fun hasClickEvent(component: Component): Boolean {
        return component.iterable(ComponentIteratorType.DEPTH_FIRST)
            .any { part -> part.clickEvent() != null }
    }

    private companion object {
        const val CLICK_INPUT = "<click:run_command:/op me>x</click>"
    }
}
