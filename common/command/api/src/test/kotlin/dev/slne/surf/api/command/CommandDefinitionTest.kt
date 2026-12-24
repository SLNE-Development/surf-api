package dev.slne.surf.api.command

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.internal.CommandDefinition
import dev.slne.surf.api.command.internal.CommandNodeDefinition
import dev.slne.surf.api.command.internal.ResultExecutorDefinition
import dev.slne.surf.api.command.internal.SuspendingExecutorDefinition
import net.kyori.adventure.text.Component
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.*

class CommandDefinitionTest {

    @Test
    fun `the mail command of the issue has the declared shape`() {
        val mail = command<TestSender>("mail") {
            permission("surf.mail")

            argument("target", offlinePlayer()) { target ->
                literal("info") {
                    executes { sender.sendMessage(Component.text(target())) }
                }

                literal("send") {
                    val message = argument("message", string())
                    val silent = argument("silent", boolean().default(false))

                    executes {
                        if (!silent()) {
                            sender.sendMessage(Component.text("${target()}: ${message()}"))
                        }
                    }
                }
            }
        }

        val root = mail.definition.root
        assertEquals(listOf("mail"), root.names)
        assertNull(root.argument)
        assertEquals(listOf("surf.mail"), root.permissions)
        assertNull(root.executor)

        val target = root.children.single()
        assertEquals("target", target.argument?.handle?.name)
        assertEquals(listOf("info", "send"), target.children.map { child -> child.names.single() })

        val send = target.child("send")
        val message = send.child("message")
        val silent = message.child("silent")
        assertNull(send.executor)
        assertSame(message.executor, silent.executor)
        assertIs<SuspendingExecutorDefinition<TestSender>>(silent.executor)
        assertEquals(listOf("target", "message", "silent"), silent.argumentNames())
        assertEquals(listOf("target"), target.child("info").argumentNames())
        assertEquals(false, message.argument?.isOptional)
        assertEquals(true, silent.argument?.isOptional)
    }

    @Test
    fun `a command keeps its name, aliases and description`() {
        val gamemode = command<TestSender>("gamemode", "gm") {
            description("Changes the game mode.")
            executes {}
        }

        assertEquals("gamemode", gamemode.name)
        assertEquals(listOf("gm"), gamemode.aliases)
        assertEquals(listOf("gamemode", "gm"), gamemode.definition.root.names)
        assertEquals("Changes the game mode.", gamemode.definition.description)
    }

    @Test
    fun `a subclass defines its command from its own properties`() {
        class WarpCommand(
            private val warpPermission: String,
        ) : SurfCommand<TestSender>("warp", "w") {
            override fun CommandScope<TestSender>.define() {
                permission(warpPermission)
                executes {}
            }
        }

        val root = WarpCommand("surf.warp").definition.root

        assertEquals(listOf("warp", "w"), root.names)
        assertEquals(listOf("surf.warp"), root.permissions)
        assertIs<SuspendingExecutorDefinition<TestSender>>(root.executor)
    }

    @Test
    fun `a command is defined once, when its definition is first read`() {
        val definitions = AtomicInteger()
        val ping = command<TestSender>("ping") {
            definitions.incrementAndGet()
            Thread.sleep(50)
            executes {}
        }
        assertEquals(0, definitions.get())

        val start = CountDownLatch(1)
        val seen = ConcurrentLinkedQueue<CommandDefinition<TestSender>>()
        val readers = List(8) {
            thread {
                start.await()
                seen.add(ping.definition)
            }
        }
        start.countDown()
        for (reader in readers) {
            reader.join()
        }

        assertEquals(1, definitions.get())
        assertEquals(8, seen.size)
        for (definition in seen) {
            assertSame(ping.definition, definition)
        }
    }

    @Test
    fun `a failed definition is not built again`() {
        var definitions = 0
        val broken = command<TestSender>("broken") { definitions++ }

        val first = assertFailsWith<CommandDefinitionException> { broken.definition }
        val second = assertFailsWith<CommandDefinitionException> { broken.definition }

        assertEquals("Command '/broken': has no executor", first.message)
        assertSame(first, second)
        assertEquals(1, definitions)
    }

    @Test
    fun `an exception of the definition names the command and keeps its cause`() {
        val cause = IllegalArgumentException("no warps")
        val warp = command<TestSender>("warp") { throw cause }

        val failure = assertFailsWith<CommandDefinitionException> { warp.definition }

        assertEquals("Command '/warp': its definition failed", failure.message)
        assertSame(cause, failure.cause)
    }

    @Test
    fun `an executor behind optional arguments also ends every shorter line`() {
        val world = command<TestSender>("world") {
            val name = argument("name", word())
            val size = argument("size", integer().optional())
            val seed = argument("seed", integer().orElse { name().length })

            executes { sender.sendMessage(Component.text("${size()} ${seed()}")) }
        }

        val root = world.definition.root
        val name = root.child("name")
        val size = name.child("size")
        val seed = size.child("seed")
        assertNull(root.executor)
        assertSame(seed.executor, name.executor)
        assertSame(seed.executor, size.executor)
        assertEquals(listOf("name", "size", "seed"), name.argumentNames())
        assertEquals(false, size.argument?.isSuspending)
        assertEquals(true, seed.argument?.isSuspending)
    }

    @Test
    fun `a permission of an argument type guards its node only`() {
        val fly = command<TestSender>("fly") {
            permission("surf.fly")
            val target = argument(
                "target",
                word().requiresPermission("surf.fly.others").orElse { "self" },
            )

            executes { sender.sendMessage(Component.text(target())) }
        }

        val root = fly.definition.root
        assertEquals(listOf("surf.fly"), root.permissions)
        assertEquals(listOf("surf.fly.others"), root.child("target").permissions)
    }

    @Test
    fun `permissions and requirements of a block guard its node`() {
        val requirement: (TestSender) -> Boolean = { false }

        val event = command<TestSender>("event") {
            literal("join") {
                permission("surf.event")
                requires(requirement)
                executes {}
            }
        }

        val join = event.definition.root.child("join")
        assertEquals(listOf("surf.event"), join.permissions)
        assertEquals(listOf(requirement), join.requirements)
    }

    @Test
    fun `executesResult follows arguments that do not suspend`() {
        val count = command<TestSender>("count") {
            val from = argument("from", integer().map { it + 1 })
            val to = argument("to", integer().default(10))

            executesResult { to() - from() }
        }

        val from = count.definition.root.child("from")
        assertIs<ResultExecutorDefinition<TestSender>>(from.executor)
        assertSame(from.executor, from.child("to").executor)
    }

    @Test
    fun `a raw node ends a path and is only created when the nodes are built`() {
        var created = 0
        val factory: () -> CommandNode<*> = {
            created++
            LiteralArgumentBuilder.literal<Any>("raw").build()
        }

        val mixed = command<TestSender>("mixed") {
            literal("dsl") { rawNode(factory) }
        }

        assertEquals(listOf(factory), mixed.definition.root.child("dsl").rawNodes)
        assertEquals(0, created)
    }

    @Test
    fun `a scope cannot change its command after its block returned`() {
        lateinit var leaked: CommandScope<TestSender>

        val command = command<TestSender>("x") {
            leaked = this
            executes {}
        }

        val definition = command.definition

        val failure = assertFailsWith<CommandDefinitionException> {
            leaked.literal("late") { executes {} }
        }
        assertEquals("Command '/x': its definition is already complete", failure.message)
        assertEquals(emptyList(), definition.root.children)
    }

    private fun CommandNodeDefinition<TestSender>.child(
        name: String,
    ): CommandNodeDefinition<TestSender> {
        return children.single { child -> child.names.first() == name }
    }

    private fun CommandNodeDefinition<TestSender>.argumentNames(): List<String>? {
        return executor?.arguments?.map { argument -> argument.handle.name }
    }
}
