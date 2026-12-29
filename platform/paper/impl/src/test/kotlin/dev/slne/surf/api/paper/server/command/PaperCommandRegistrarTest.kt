package dev.slne.surf.api.paper.server.command

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.impl.registration.CommandLabels
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.command.suggestsWith
import dev.slne.surf.api.paper.command.node
import io.mockk.every
import io.mockk.mockk
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.plugin.configuration.PluginMeta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.util.*
import java.util.concurrent.TimeUnit
import kotlin.test.*

class PaperCommandRegistrarTest {

    private val scope = CoroutineScope(SupervisorJob())
    private val registrar = PaperCommandRegistrar(mockk(), mockk())
    private val meta = mockk<PluginMeta> { every { name } returns "Shop" }
    private val registered = ArrayList<LiteralCommandNode<CommandSourceStack>>()
    private val descriptions = ArrayList<String?>()
    private val aliasLists = ArrayList<Collection<String>>()
    private val takenLabels = HashSet<String>()
    private val commands = mockk<Commands> {
        every { register(meta, any(), any(), any<Collection<String>>()) } answers {
            val node = secondArg<LiteralCommandNode<CommandSourceStack>>()
            val aliases = arg<Collection<String>>(3)
            registered += node
            descriptions += arg<String?>(2)
            aliasLists += aliases

            (listOf(node.literal) + aliases).filterNotTo(HashSet()) { it in takenLabels }
        }
    }

    @AfterTest
    fun cancelRuns() {
        scope.cancel()
    }

    @Test
    fun `each event registers new nodes with the description and the aliases`() {
        publish(
            command("shop", "market") {
                description("Trades items.")
                executes { }
            },
        )

        registrar.register(commands)
        registrar.register(commands)

        assertEquals(listOf("shop", "shop"), registered.map { node -> node.literal })
        assertNotSame(registered.first(), registered.last())
        assertEquals(listOf("Trades items.", "Trades items."), descriptions.toList())
        assertEquals(listOf("market"), aliasLists.first().toList())
    }

    @Test
    fun `a registry that was not published registers nothing`() {
        registry().register(command("shop") { executes { } })

        registrar.register(commands)

        assertEquals(emptyList(), registered.toList())
    }

    @Test
    fun `a label that Paper did not grant is logged with its plugin`() {
        takenLabels += "market"
        publish(command("shop", "market") { executes { } })

        val events = CapturedLog.during { registrar.register(commands) }

        assertEquals(
            "Paper did not register the label 'market' of /shop of Shop; another command has it.",
            events.single().message.formattedMessage.substringBefore(" [CONTEXT"),
        )
    }

    @Test
    fun `a command that cannot be compiled is logged and leaves the others`() {
        publish(
            command("broken") {
                literal("list") { executes { } }
                node { Commands.literal("list").build() }
            },
            command("shop") { executes { } },
        )

        val events = CapturedLog.during { registrar.register(commands) }

        assertEquals(listOf("shop"), registered.map { node -> node.literal })
        assertEquals(
            "Failed to register /broken of Shop",
            events.single().message.formattedMessage.substringBefore(" [CONTEXT"),
        )
    }

    @Test
    fun `a quit cancels the suggestion requests of the player`() {
        publish(
            command("warp") {
                argument("name", word().suggestsWith { awaitCancellation() }) { executes { } }
            },
        )
        registrar.register(commands)
        val dispatcher = CommandDispatcher<CommandSourceStack>()
        dispatcher.root.addChild(registered.single())
        val playerUuid = UUID.randomUUID()
        val player = mockk<Player> { every { uniqueId } returns playerUuid }
        val source = mockk<CommandSourceStack> { every { sender } returns player }

        val request = dispatcher.getCompletionSuggestions(dispatcher.parse("warp ", source))
        assertFalse(request.isDone)
        CommandRequestQuitListener(registrar).onQuit(
            mockk { every { this@mockk.player } returns player },
        )

        assertTrue(request.get(10, TimeUnit.SECONDS).isEmpty)
    }

    private fun registry(): OwnedCommandRegistry<CommandSender> {
        return OwnedCommandRegistry(
            owner = CommandOwner("Shop", scope),
            senderType = CommandSender::class.java,
            labels = CommandLabels(),
        )
    }

    private fun publish(vararg published: SurfCommand<CommandSender>) {
        val registry = registry()
        for (command in published) {
            registry.register(command)
        }

        registrar.publish(meta, registry)
    }
}
