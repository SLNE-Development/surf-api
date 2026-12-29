package dev.slne.surf.api.minestom.server.impl.command.surf

import dev.slne.surf.api.command.contract.*
import dev.slne.surf.api.core.command.KnownPlayers
import dev.slne.surf.api.core.service.PlayerLookupService
import dev.slne.surf.api.minestom.command.MinestomCommandSource
import dev.slne.surf.api.minestom.permission.MinestomPermissions
import dev.slne.surf.api.minestom.server.impl.command.MinestomCommandAPIService
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.minestom.server.event.EventNode
import net.minestom.server.event.player.PlayerDisconnectEvent
import net.minestom.server.network.packet.server.play.TabCompletePacket
import net.minestom.testing.Env
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger

private val KNOWN_PLAYER = CommandContractPlayer(
    name = "ContractPlayer",
    uuid = UUID.fromString("0f3c6b5e-9d1a-4c2e-8b7a-5e4d3c2b1a09"),
)

/**
 * The [CommandContractHarness] of Minestom: the registrar and the command handling that a server
 * installs, on the command manager of [env], with surf players as senders.
 */
internal class MinestomCommandContractHarness(private val env: Env) : CommandContractHarness {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commands = MinestomCommandRegistrar(scope)
    private val service = MinestomCommandAPIService()
    private val node = EventNode.all("command-contract")
    private val instance = env.createEmptyInstance()
    private val senders = ArrayList<ContractPlayerSender>()
    private val transactions = AtomicInteger()
    private val root = installPlayerRoot { context ->
        context.beanFactory.registerSingleton("knownPlayers", SingleKnownPlayer)
        context.beanFactory.registerSingleton("playerLookup", mockk<PlayerLookupService>())
    }
    private var isStarted = false

    override val registry = commands.registryFor("Contract", scope)

    override val missingFeatures = mapOf(
        CommandContractFeature.OWNING_THREADS to
                "Minestom runs a command on the thread that receives it.",
        CommandContractFeature.HELP to "Minestom has no help.",
    )

    override val knownPlayer: CommandContractPlayer = KNOWN_PLAYER

    init {
        env.process().eventHandler().addChild(node)
        service.start(node, commands)
    }

    override fun start() {
        commands.publish(registry)
        isStarted = true
        for (sender in senders) {
            sender.refreshClientTree()
        }
    }

    override fun newSender(vararg permissions: String): CommandContractSender {
        val player = env.recordingPlayer(instance, permissions.toSet())
        val sender = ContractPlayerSender(player)
        senders.add(sender)

        return sender
    }

    override fun advance() {
        env.tick()
        Thread.sleep(1)
    }

    override fun close() {
        for (sender in senders) {
            sender.player.remove()
        }

        service.stop()
        env.process().eventHandler().removeChild(node)
        env.destroyInstance(instance)
        MinestomPermissions.installProvider(null)
        scope.cancel()
        uninstallPlayerRoot(root)
    }

    private inner class ContractPlayerSender(val player: RecordingPlayer) : CommandContractSender {
        override val audience: Audience get() = player

        override val messages: List<Component> get() = player.messages

        private var pendingResponse: CompletableFuture<TabCompletePacket>? = null

        override fun run(line: String): Int? {
            if (!commands.owns(line.substringBefore(' '))) return null

            return commands.dispatch(MinestomCommandSource(player), line)
        }

        /**
         * Does what a client does: it completes the name of a command from its command tree and
         * asks the server for everything after it. A request that the server has not answered once
         * the next one is sent has no suggestions.
         */
        override fun suggest(line: String): CompletableFuture<List<CommandContractSuggestion>> {
            if (' ' !in line) return CompletableFuture.completedFuture(commandNames(line))

            val typed = "/$line"
            val superseded = pendingResponse
            val response = env.requestCompletion(player, transactions.incrementAndGet(), typed)
            superseded?.complete(TabCompletePacket(0, 0, 0, emptyList()))
            pendingResponse = response

            return response.thenApply { completion ->
                completion.matches().map { match ->
                    val accepted = typed.replaceRange(
                        completion.start(),
                        completion.start() + completion.length(),
                        match.match(),
                    )

                    CommandContractSuggestion(accepted.removePrefix("/"), match.tooltip())
                }
            }
        }

        private fun commandNames(typed: String): List<CommandContractSuggestion> {
            val declared = player.declarations.last()
            val root = declared.nodes()[declared.rootIndex()]

            return root.children()
                .map { index -> declared.nodes()[index].name() }
                .filter { name -> name != typed && name.startsWith(typed) }
                .map { name -> CommandContractSuggestion(completion = name, tooltip = null) }
        }

        override fun clientTree(label: String): List<String> {
            return player.declarations.last().linesOf(label)
        }

        override fun refreshClientTree() {
            if (!isStarted) return

            val declared = player.declarations.size
            player.refreshCommands()
            while (player.declarations.size == declared) {
                advance()
            }
        }

        override fun disconnect() {
            env.process().eventHandler().call(PlayerDisconnectEvent(player))
        }
    }

    private object SingleKnownPlayer : KnownPlayers {
        override fun onlineNames(viewer: Audience): Collection<String> = listOf(KNOWN_PLAYER.name)

        override fun uuidOf(name: String): UUID? {
            return KNOWN_PLAYER.uuid.takeIf { name.equals(KNOWN_PLAYER.name, ignoreCase = true) }
        }

        override fun isKnown(uuid: UUID): Boolean = uuid == KNOWN_PLAYER.uuid

        override fun cachedNames(): Collection<String> = emptyList()
    }
}
