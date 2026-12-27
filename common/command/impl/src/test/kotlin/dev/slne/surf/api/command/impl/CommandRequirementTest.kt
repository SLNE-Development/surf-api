package dev.slne.surf.api.command.impl

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.argument.boolean
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.requiresPermission
import org.junit.jupiter.api.Test
import kotlin.test.*

class CommandRequirementTest {

    @Test
    fun `a permission guards its node`() {
        val compiled = CompiledCommand(
            command("warp") {
                literal("set") {
                    permission("warp.set")
                    executes { }
                }
                literal("list") { executes { } }
            },
        )

        assertFailsWith<CommandSyntaxException> { compiled.execute("warp set") }
        assertEquals(listOf("list"), compiled.suggestions("warp "))
        assertEquals(1, compiled.execute("warp set", sourceWith("warp.set")))
        assertEquals(listOf("list", "set"), compiled.suggestions("warp ", sourceWith("warp.set")))
    }

    @Test
    fun `a requirement guards its node`() {
        var isOpen = false
        val compiled = CompiledCommand(
            command("shop") {
                requires { isOpen }
                executes { }
            },
        )

        assertFailsWith<CommandSyntaxException> { compiled.execute("shop") }
        assertEquals(emptyList(), compiled.suggestions("sh"))

        isOpen = true

        assertEquals(1, compiled.execute("shop"))
        assertEquals(listOf("shop"), compiled.suggestions("sh"))
    }

    @Test
    fun `a permission of an argument type guards its node and its native suggestions`() {
        val compiled = CompiledCommand(
            command("fly") {
                argument("silent", boolean().requiresPermission("fly.silent").default(false))
                executes { }
            },
        )

        assertEquals(emptyList(), compiled.suggestions("fly "))
        assertFailsWith<CommandSyntaxException> { compiled.execute("fly true") }
        assertEquals(1, compiled.execute("fly"))
        assertEquals(
            listOf("false", "true"),
            compiled.suggestions("fly ", sourceWith("fly.silent")),
        )
    }

    @Test
    fun `each command with a requirement that throws is logged`() {
        val names = listOf("broken", "defect")
        val compiled = names.map { name ->
            CompiledCommand(
                command(name) {
                    requires { error("no $name") }
                    executes { }
                },
            )
        }

        val events = CapturedLog.during {
            for (node in compiled.flatMap { it.nodes }) {
                assertFalse(node.canUse(sourceWith()))
            }
        }

        assertEquals(listOf("no broken", "no defect"), events.map { event -> event.thrown.message })
    }

    @Test
    fun `a requirement that throws counts as false and is logged once`() {
        val failure = IllegalStateException("no shop")
        val compiled = CompiledCommand(
            command("shop", "market") {
                requires { throw failure }
                executes { }
            },
        )

        val events = CapturedLog.during {
            for (node in compiled.nodes) {
                assertFalse(node.canUse(sourceWith()))
                assertFalse(node.canUse(sourceWith()))
            }
        }

        val event = assertNotNull(events.singleOrNull())
        assertSame(failure, event.thrown)
        assertEquals(
            "A requirement of '/shop' of Test failed; the sender is refused.",
            event.message.formattedMessage.substringBefore(" [CONTEXT"),
        )
    }
}
