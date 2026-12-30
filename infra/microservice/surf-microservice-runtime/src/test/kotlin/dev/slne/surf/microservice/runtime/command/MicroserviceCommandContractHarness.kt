package dev.slne.surf.microservice.runtime.command

import dev.slne.surf.api.command.contract.*
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.core.command.KnownPlayers
import dev.slne.surf.api.core.service.PlayerLookupService
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.microservice.api.command.MicroserviceCommandSource
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList

private val KNOWN_PLAYER = CommandContractPlayer(
    name = "ContractPlayer",
    uuid = UUID.fromString("0f3c6b5e-9d1a-4c2e-8b7a-5e4d3c2b1a09"),
)

/**
 * The [CommandContractHarness] of a microservice: the registrar that the console and the command
 * socket use, with senders that hold exactly their permissions.
 */
internal class MicroserviceCommandContractHarness : CommandContractHarness {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commands = MicroserviceCommandRegistrar(CommandOwner("Contract", scope))
    private var players: AnnotationConfigApplicationContext? = null

    override val missingFeatures = mapOf(
        CommandContractFeature.OWNING_THREADS to
                "A microservice runs a command on the thread that receives its line.",
        CommandContractFeature.CLIENT_TREE to
                "The console and microservicectl keep no command tree.",
    )

    override val registry get() = commands.registry

    override val knownPlayer: CommandContractPlayer
        get() {
            installPlayers()

            return KNOWN_PLAYER
        }

    override fun start() {
        commands.publish(builtins = emptyList())
    }

    override fun newSender(vararg permissions: String): CommandContractSender {
        return ContractLineSender(permissions.toSet())
    }

    override fun advance() {
        Thread.sleep(1)
    }

    override fun helpOf(label: String): CommandContractHelp? {
        val sender = ContractLineSender(emptySet())
        val help = commands.help(sender.line).find { entry -> entry.name == label } ?: return null

        return CommandContractHelp(help.description, help.usage.joinToString(separator = "\n"))
    }

    override fun close() {
        scope.cancel()

        val installed = players
        if (installed != null) {
            SurfContexts.uninstall()
            installed.close()
        }
    }

    /**
     * Installs a root context that knows [KNOWN_PLAYER], which `offlinePlayer()` reads.
     */
    private fun installPlayers() {
        if (players != null) return

        val context = AnnotationConfigApplicationContext()
        context.beanFactory.registerSingleton("knownPlayers", SingleKnownPlayer)
        context.beanFactory.registerSingleton("playerLookup", mockk<PlayerLookupService>())
        context.refresh()
        SurfContexts.install(context)
        players = context
    }

    private inner class ContractLineSender(permissions: Set<String>) : CommandContractSender {
        private val recorded = CopyOnWriteArrayList<Component>()

        val line = object : CommandLine(
            source = MicroserviceCommandSource.CONSOLE,
            scope = scope,
            output = object : CommandOutput {
                override fun sendLine(message: Component) {
                    recorded.add(message)
                }

                override fun sendError(message: Component) {
                    recorded.add(message)
                }
            },
        ) {
            override fun hasPermission(permission: String): Boolean = permission in permissions
        }

        override val audience: Audience get() = line

        override val messages: List<Component> get() = recorded

        override fun run(line: String): Int? {
            return commands.dispatch(this.line, line)
        }

        override fun suggest(line: String): CompletableFuture<List<CommandContractSuggestion>> {
            return commands.suggest(this.line, line).thenApply { suggestions ->
                suggestions.list.map { suggestion ->
                    CommandContractSuggestion(
                        completion = suggestion.apply(line),
                        tooltip = (suggestion.tooltip as ComponentLike?)?.asComponent(),
                    )
                }
            }
        }

        override fun disconnect() {
            commands.cancelSuggestions(line)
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
