package dev.slne.surf.api.minestom.server.impl.command.surf

import com.mojang.brigadier.arguments.ArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import dev.slne.surf.api.command.*
import dev.slne.surf.api.command.argument.duration
import dev.slne.surf.api.command.argument.integer
import dev.slne.surf.api.command.argument.string
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.messages.Colors
import dev.slne.surf.api.messages.adventure.plain
import dev.slne.surf.api.minestom.command.*
import dev.slne.surf.api.minestom.command.dsl.anyExecutor
import dev.slne.surf.api.minestom.command.executor.GENERIC_COMMAND_FAILURE
import dev.slne.surf.api.minestom.server.impl.command.MinestomCommandAPIService
import dev.slne.surf.api.minestom.server.impl.command.brigadier.sendTranslated
import dev.slne.surf.api.minestom.server.surfMinestomServer
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.TranslatableComponent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.minestom.server.command.ArgumentParserType
import net.minestom.server.command.CommandSender
import net.minestom.server.command.builder.Command
import net.minestom.server.command.builder.CommandResult
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.Entity
import net.minestom.server.entity.EntityType
import net.minestom.server.event.EventNode
import net.minestom.server.network.packet.server.play.DeclareCommandsPacket
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.concurrent.TimeUnit

@EnvTest
class MinestomCommandRegistrarTest {

    @Test
    fun `a label is unique across both dispatchers and native commands`(env: Env) {
        withCommands(env) { commands ->
            val manager = env.process().command()
            val native = Command("native-first")
            manager.register(native)

            try {
                CommandAPICommand("port-first").anyExecutor { _, _ -> }.register()

                for (taken in listOf("native-first", "Port-First")) {
                    val failure = assertThrows<CommandDefinitionException> {
                        commands.serverCommands.register(command(taken) { executes { } })
                    }
                    assertTrue(taken in failure.message.orEmpty(), failure.message)
                }

                commands.serverCommands.register(command("dsl-first") { executes { } })

                assertThrows<IllegalStateException> {
                    CommandAPICommand("dsl-first").anyExecutor { _, _ -> }.register()
                }
                assertThrows<IllegalStateException> { manager.register(Command("dsl-first")) }
                assertThrows<CommandDefinitionException> {
                    commands.serverCommands.register(command("DSL-First") { executes { } })
                }
            } finally {
                manager.unregister(native)
            }
        }
    }

    @Test
    fun `a command runs and is completed under its labels in any case`(env: Env) {
        withCommands(env) { commands ->
            var runs = 0
            commands.serverCommands.register(
                command("Shop", "market") {
                    executes { runs++ }
                    argument("item", word().suggests { listOf("apple") }) { executes { } }
                },
            )
            val manager = env.process().command()
            val player = env.recordingPlayer(env.createFlatInstance())

            assertEquals(CommandResult.Type.SUCCESS, manager.execute(player, "shop").type)
            assertEquals(CommandResult.Type.SUCCESS, manager.execute(player, "MARKET").type)
            assertEquals(2, runs)

            val response = env.requestCompletion(player, transactionId = 1, text = "/SHOP a")

            val matches = response.get(5, TimeUnit.SECONDS).matches()
            assertEquals(listOf("apple"), matches.map { match -> match.match() })
        }
    }

    @Test
    fun `a superseded suggestion request gets no response`(env: Env) {
        withCommands(env) { commands ->
            commands.serverCommands.register(
                command("warp") {
                    argument("name", word().suggests { awaitCancellation() }) { executes { } }
                },
            )
            val player = env.recordingPlayer(env.createFlatInstance())

            val superseded = env.requestCompletion(player, transactionId = 1, text = "/warp a")
            env.requestCompletion(player, transactionId = 2, text = "/warp ab")

            assertFalse(superseded.isDone)
        }
    }

    @Test
    fun `a registration after the server was bound throws`(env: Env) {
        var isBound = false
        withCommands(env, isServerBound = { isBound }) { commands ->
            commands.serverCommands.register(command("before-bind") { executes { } })
            isBound = true

            val failure = assertThrows<IllegalStateException> {
                commands.serverCommands.register(command("after-bind") { executes { } })
            }

            assertEquals(
                "The command /after-bind cannot be registered after the server was bound.",
                failure.message,
            )
            assertFalse(commands.owns("after-bind"))
        }
    }

    @Test
    fun `server code registers commands and runs a line with a changed source`(env: Env) {
        val server = surfMinestomServer {
            playerFactory { connection, profile ->
                RecordingPlayer(connection, profile, permissions = emptySet())
            }
        }

        try {
            val seen = ArrayList<Any?>()
            server.commands.register(
                command("where") {
                    executesResult {
                        seen.add(sender)
                        seen.add(position)
                        seen.add(playerOrThrow().username)
                        7
                    }
                },
            )
            val manager = env.process().command()
            val player = env.connectRecorded(env.createFlatInstance())
            val position = Pos(1.0, 2.0, 3.0)
            val source = MinestomCommandSource(manager.consoleSender)
                .copy(executor = player, position = position)

            val result = source.execute("where")

            assertEquals(7, result)
            assertEquals(listOf(manager.consoleSender, position, "Recorded"), seen)
            assertEquals(CommandResult.Type.SUCCESS, manager.execute(player, "where").type)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `a syntax failure keeps vanilla's layout and a command failure has none`(env: Env) {
        withCommands(env) { commands ->
            commands.serverCommands.register(
                command("shop") {
                    literal("buy") {
                        argument("amount", integer()) { executes { } }
                    }
                    literal("closed") {
                        executes { fail(Component.text("The shop is closed.")) }
                    }
                },
            )
            val manager = env.process().command()
            val player = env.recordingPlayer(env.createFlatInstance())

            val syntax = manager.execute(player, "shop buy many")

            assertEquals(CommandResult.Type.INVALID_SYNTAX, syntax.type)
            val report = player.messages.single().parts()
            assertTrue(report.any { it.isTranslation("command.unknown.argument") }, "$report")
            assertTrue(report.any { it.isTranslation("command.context.here") }, "$report")
            val marked = report.filterIsInstance<TextComponent>().single { part ->
                part.decoration(TextDecoration.UNDERLINED) == TextDecoration.State.TRUE
            }
            assertEquals("many", marked.content())

            manager.execute(player, "shop closed")

            val failure = player.messages.last()
            assertEquals("The shop is closed.", (failure as TextComponent).content())
            assertEquals(NamedTextColor.RED, failure.color())
        }
    }

    @Test
    fun `a sender that is no player reads a failure of the dsl in english`(env: Env) {
        withCommands(env) { commands ->
            commands.serverCommands.register(mute())
            val messages = ArrayList<Component>()
            val console = mockk<CommandSender>(relaxed = true) {
                every { sendMessage(any<Component>()) } answers { messages.add(firstArg()) }
            }
            val manager = env.process().command()

            manager.execute(console, "mute for abc")
            manager.execute(console, "mute check abc")
            manager.execute(console, "mute self")

            assertEquals(
                listOf(
                    "Invalid value \"abc\"",
                    "Invalid value \"abc\"",
                    "A player is required to run this command here",
                ),
                messages.map { message ->
                    message.plain().removePrefix(Colors.ERROR_PREFIX.plain())
                },
            )
        }
    }

    @Test
    fun `a message with a key of the dsl reaches a sender that is no player in english`() {
        val messages = ArrayList<Component>()
        val console = mockk<CommandSender>(relaxed = true) {
            every { sendMessage(any<Component>()) } answers { messages.add(firstArg()) }
        }

        console.sendTranslated(Component.translatable("permissions.requires.entity"))

        assertEquals("An entity is required to run this command here", messages.single().plain())
    }

    @Test
    fun `a player gets the keys of a failure of the dsl without a fallback`(env: Env) {
        withCommands(env) { commands ->
            commands.serverCommands.register(mute())
            val player = env.recordingPlayer(env.createFlatInstance())
            val manager = env.process().command()

            manager.execute(player, "mute for abc")

            val translation = player.messages.single()
                .parts()
                .filterIsInstance<TranslatableComponent>()
                .single()
            assertEquals("argument.enum.invalid", translation.key())
            assertEquals("abc", translation.arguments().single().asComponent().plain())
            assertNull(translation.fallback())
        }
    }

    @Test
    fun `a reply goes to the player a line runs as and the second text to the sender`(env: Env) {
        withCommands(env) { commands ->
            val reply = Component.text("Warp created.")
            val textForSender = Component.text("The warp of another was created.")
            commands.serverCommands.register(
                command("warp") {
                    executes { sendReply(reply, toSender = textForSender) }
                },
            )
            val instance = env.createFlatInstance()
            val issuer = env.recordingPlayer(instance)
            val other = env.recordingPlayer(instance)
            val source = MinestomCommandSource(issuer)

            commands.dispatch(source, "warp")
            commands.dispatch(source.copy(executor = Entity(EntityType.ZOMBIE)), "warp")

            assertEquals(listOf(reply, reply), issuer.messages)
            assertEquals(emptyList<Component>(), other.messages)

            commands.dispatch(source.copy(executor = other), "warp")

            assertEquals(listOf(reply, reply, textForSender), issuer.messages)
            assertEquals(listOf(reply), other.messages)
        }
    }

    @Test
    fun `a raw node whose command throws answers its sender and cancels the line`(env: Env) {
        withCommands(env) { commands ->
            commands.serverCommands.register(
                command("raw") {
                    node {
                        LiteralArgumentBuilder.literal<MinestomCommandSource>("boom")
                            .executes { error("The raw node fails.") }
                            .build()
                    }
                },
            )
            val player = env.recordingPlayer(env.createFlatInstance())

            val result = env.process().command().execute(player, "raw boom")

            assertEquals(CommandResult.Type.CANCELLED, result.type)
            assertEquals(GENERIC_COMMAND_FAILURE, player.messages.single())
        }
    }

    @Test
    fun `a failure of a Brigadier type keeps its formatting`(env: Env) {
        withCommands(env) { commands ->
            val item = nativeArgument("test:item") {
                ArgumentType<String> { _ ->
                    throw commandFailure(Component.text("No such item.", NamedTextColor.GOLD))
                }
            }
            commands.serverCommands.register(
                command("give") {
                    argument("item", item) { executes { } }
                },
            )
            val player = env.recordingPlayer(env.createFlatInstance())

            env.process().command().execute(player, "give stick")

            val report = player.messages.single().parts()
            assertTrue(
                report.any { part ->
                    part is TextComponent && part.content() == "No such item." &&
                            part.color() == NamedTextColor.GOLD
                },
                "$report",
            )
        }
    }

    @Test
    fun `the client is declared the nodes the player may use, with their parsers`(env: Env) {
        withCommands(env) { commands ->
            commands.serverCommands.register(
                command("tree", "tr") {
                    literal("admin") {
                        permission("tree.admin")
                        executes { }
                    }
                    argument("count", integer(min = 1, max = 5)) { executes { } }
                    literal("note") {
                        argument("title", string()) {
                            argument("name", word()) { executes { } }
                        }
                    }
                },
            )
            val player = env.recordingPlayer(env.createFlatInstance())

            val packet = env.process().command().createDeclareCommandsPacket(player)

            val lines = listOf(
                "tree",
                "tree note",
                "tree note <title>",
                "tree note <title> <name>",
                "tree <count>",
            )
            assertEquals(lines.toSet(), packet.linesOf("tree").toSet())
            assertEquals("tr", packet.linesOf("tr").first())
            val count = packet.nodes().first { node -> node.name() == "count" }
            assertEquals(ArgumentParserType.INTEGER, count.parser())
            assertEquals(0, count.flags().toInt() and DeclareCommandsPacket.HAS_SUGGESTION_TYPE)
        }
    }

    @Test
    fun `refreshes that arrive together send the commands once, on the next tick`(env: Env) {
        withCommands(env) {
            val player = env.recordingPlayer(env.createFlatInstance())
            env.tick()
            val declared = player.declarations.size

            repeat(50) { player.refreshCommands() }

            assertEquals(declared, player.declarations.size)

            env.tick()
            env.tick()

            assertEquals(declared + 1, player.declarations.size)
        }
    }

    private fun mute(): SurfCommand<CommandSender> {
        return command("mute") {
            literal("for") {
                argument("time", duration()) { executes { } }
            }
            literal("check") {
                argument("time", duration()) { executesResult { 1 } }
            }
            literal("self") {
                executes { playerOrThrow() }
            }
        }
    }

    private fun withCommands(
        env: Env,
        isServerBound: () -> Boolean = { false },
        block: (MinestomCommandRegistrar) -> Unit,
    ) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val commands = MinestomCommandRegistrar(scope, isServerBound)
        val service = MinestomCommandAPIService()
        val node = EventNode.all("command-registrar-test")
        val root = installPlayerRoot()
        env.process().eventHandler().addChild(node)
        service.start(node, commands)

        try {
            block(commands)
        } finally {
            service.stop()
            env.process().eventHandler().removeChild(node)
            scope.cancel()
            uninstallPlayerRoot(root)
        }
    }

    private fun Component.parts(): List<Component> {
        val arguments = if (this is TranslatableComponent) {
            arguments().map { argument -> argument.asComponent() }
        } else {
            emptyList()
        }

        return listOf(this) + (arguments + children()).flatMap { part -> part.parts() }
    }

    private fun Component.isTranslation(key: String): Boolean {
        return this is TranslatableComponent && key() == key
    }
}
