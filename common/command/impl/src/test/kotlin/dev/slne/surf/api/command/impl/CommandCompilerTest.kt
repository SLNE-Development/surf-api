package dev.slne.surf.api.command.impl

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.builder.RequiredArgumentBuilder
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.slne.surf.api.command.*
import dev.slne.surf.api.command.argument.boolean
import dev.slne.surf.api.command.argument.word
import net.kyori.adventure.audience.Audience
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CommandCompilerTest {

    @Test
    fun `literals, aliases, optional arguments and raw nodes become the tree`() {
        val compiled = CompiledCommand(warpCommand())

        val children = listOf(
            "  list *",
            "  ls *",
            "  <name> *",
            "    <silent> *",
            "  reload",
            "    <ticks> *",
        )
        assertEquals(
            listOf("warp") + children + "w" + children,
            compiled.nodes.flatMap { node -> node.outline() },
        )
    }

    @Test
    fun `each line runs the executor of its definition`() {
        val command = warpCommand()
        val compiled = CompiledCommand(command)

        compiled.execute("warp list")
        compiled.execute("warp ls")
        compiled.execute("w list")
        compiled.execute("warp spawn")
        compiled.execute("warp spawn true")

        val (list, name) = command.definition.root.children
        assertEquals(
            listOf(list.executor, list.executor, list.executor, name.executor, name.executor),
            compiled.invoker.executors,
        )
    }

    @Test
    fun `a raw node runs its own command`() {
        val compiled = CompiledCommand(warpCommand())

        assertEquals(20, compiled.execute("warp reload 20"))
        assertEquals(emptyList(), compiled.invoker.executors)
    }

    @Test
    fun `an argument type is created anew for every compilation`() {
        var created = 0
        val command = command<TestSender>("count") {
            argument("amount", countingIntegers { created++ })
            executes { }
        }
        val compiled = CompiledCommand(command)

        compiled.compiler.compile(command)

        assertEquals(2, created)
    }

    @Test
    fun `a raw node with the name of a node beside it is an error`() {
        val command = command<TestSender>("warp") {
            literal("list") { executes { } }
            rawNode { LiteralArgumentBuilder.literal<TestSource>("list").build() }
        }

        val exception = assertFailsWith<CommandDefinitionException> { CompiledCommand(command) }

        assertEquals("Command '/warp': 'list' is declared twice", exception.message)
    }

    @Test
    fun `a raw node with the name of an alias beside it is an error`() {
        val command = command<TestSender>("warp") {
            literal("admin") {
                literal("list", "ls") { executes { } }
                rawNode { LiteralArgumentBuilder.literal<TestSource>("ls").build() }
            }
        }

        val exception = assertFailsWith<CommandDefinitionException> { CompiledCommand(command) }

        assertEquals("Command '/warp admin': 'ls' is declared twice", exception.message)
    }

    @Test
    fun `a copy of a literal keeps the guard of its suggestions`() {
        val compiled = CompiledCommand(
            command("warp") {
                permission("warp.use")
                executes { }
            },
        )

        val copy = compiled.nodes.single().createBuilder().build() as LiteralCommandNode
        val dispatcher = dispatcherOf(listOf(copy))

        assertEquals(emptyList(), dispatcher.suggestions("wa", sourceWith()))
        assertEquals(listOf("warp"), dispatcher.suggestions("wa", sourceWith("warp.use")))
    }

    private fun countingIntegers(onCreate: () -> Unit): CommandArgumentType<Audience, Int> {
        return nativeArgument("brigadier:integer") {
            onCreate()
            IntegerArgumentType.integer()
        }
    }

    private fun warpCommand(): SurfCommand<TestSender> {
        return command("warp", "w") {
            literal("list", "ls") { executes { } }

            argument("name", word()) { name ->
                val silent = argument("silent", boolean().default(false))

                executes {
                    name()
                    silent()
                }
            }

            rawNode { reloadNode() }
        }
    }

    private fun reloadNode(): LiteralCommandNode<TestSource> {
        val ticks = RequiredArgumentBuilder
            .argument<TestSource, Int>("ticks", IntegerArgumentType.integer())
            .executes { context -> IntegerArgumentType.getInteger(context, "ticks") }

        return LiteralArgumentBuilder.literal<TestSource>("reload")
            .then(ticks)
            .build()
    }
}
