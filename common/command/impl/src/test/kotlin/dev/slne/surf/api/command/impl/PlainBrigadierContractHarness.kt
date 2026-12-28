package dev.slne.surf.api.command.impl

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.tree.ArgumentCommandNode
import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.contract.*
import dev.slne.surf.api.command.impl.execution.CommandExecution
import dev.slne.surf.api.command.impl.registration.CommandLabels
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.command.impl.suggestion.SuggestionRequests
import dev.slne.surf.api.core.command.KnownPlayers
import dev.slne.surf.api.core.service.PlayerLookupService
import dev.slne.surf.api.spring.SurfContexts
import io.mockk.mockk
import kotlinx.coroutines.*
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.util.*
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val RUN_TIMEOUT_SECONDS = 30L

private val KNOWN_PLAYER = CommandContractPlayer(
    name = "ContractPlayer",
    uuid = UUID.fromString("0f3c6b5e-9d1a-4c2e-8b7a-5e4d3c2b1a09"),
)

/**
 * The [CommandContractHarness] of plain Brigadier: the shared command implementation with the
 * smallest platform, one dispatcher and one thread that owns every sender.
 *
 * @param labels the labels of the dispatcher; harnesses that share it reject each other's labels
 * @param forwardsUnknownCommands whether a line that no command takes leaves no message, as on
 *   Velocity, which forwards such a line to the backend server
 */
internal class PlainBrigadierContractHarness(
    labels: CommandLabels = CommandLabels(),
    private val forwardsUnknownCommands: Boolean = false,
) : CommandContractHarness {
    private val owningExecutor = Executors.newSingleThreadExecutor()
    private val owningThread = owningExecutor.submit(Callable { Thread.currentThread() }).get()
    private val owningDispatcher = owningExecutor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val owner = CommandOwner("Contract", scope)
    private val requests = SuggestionRequests()
    private val compiler = CommandCompiler(
        platform = TestPlatform,
        invoker = CommandExecution(TestPlatform),
        owner = owner,
        requests = requests,
    )
    private val dispatcher = CommandDispatcher<TestSource>()
    private val descriptions = HashMap<String, String?>()
    private var players: AnnotationConfigApplicationContext? = null

    override val registry = OwnedCommandRegistry(owner, TestSender::class.java, labels)

    override val knownPlayer: CommandContractPlayer
        get() {
            installPlayers()

            return KNOWN_PLAYER
        }

    override fun start() {
        for (command in registry.complete()) {
            for (node in compiler.compile(command)) {
                dispatcher.root.addChild(node)
                descriptions[node.name] = command.definition.description
            }
        }
    }

    override fun newSender(vararg permissions: String): CommandContractSender {
        return PlainSender(TestSender(*permissions))
    }

    override fun advance() {
        Thread.sleep(1)
    }

    override fun helpOf(label: String): CommandContractHelp? {
        val node = dispatcher.root.getChild(label) ?: return null
        val usage = dispatcher.getSmartUsage(node, sourceWith()).values

        return CommandContractHelp(descriptions[label], usage.joinToString(separator = "\n"))
    }

    override fun close() {
        scope.cancel()
        owningExecutor.shutdown()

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

    private fun clientTreeOf(
        node: CommandNode<TestSource>,
        parent: String,
        source: TestSource,
    ): List<String> {
        if (!node.canUse(source)) return emptyList()

        val segment = if (node is ArgumentCommandNode<*, *>) "<${node.name}>" else node.name
        val path = if (parent.isEmpty()) segment else "$parent $segment"

        return listOf(path) + node.children.flatMap { child -> clientTreeOf(child, path, source) }
    }

    /**
     * A sender whose client tree is read anew on every call, so that a refresh has nothing to do.
     */
    private inner class PlainSender(private val sender: TestSender) : CommandContractSender {
        private val ownSource = TestSource(sender, isOwned = true, thread = owningDispatcher)
        private val foreignSource = TestSource(sender, isOwned = false, thread = owningDispatcher)

        override val audience: Audience get() = sender

        override val messages: List<Component>
            get() = (ownSource.reports + foreignSource.reports).map(::messageOf)

        override fun run(line: String): Int? {
            val task = Callable { execute(line, ownSource) }

            return owningExecutor.submit(task).get(RUN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }

        override fun runFromAnotherThread(line: String) {
            execute(line, foreignSource)
        }

        override fun isOwnedByCurrentThread(): Boolean = Thread.currentThread() === owningThread

        override fun suggest(line: String): CompletableFuture<List<CommandContractSuggestion>> {
            val parsed = dispatcher.parse(line, ownSource)

            return dispatcher.getCompletionSuggestions(parsed).thenApply { suggestions ->
                suggestions.list.map { suggestion ->
                    CommandContractSuggestion(
                        completion = suggestion.apply(line),
                        tooltip = (suggestion.tooltip as PlatformMessage?)?.component,
                    )
                }
            }
        }

        override fun clientTree(label: String): List<String> {
            val node = dispatcher.root.getChild(label) ?: return emptyList()

            return clientTreeOf(node, parent = "", source = ownSource)
        }

        override fun refreshClientTree() {
        }

        override fun disconnect() {
            requests.cancelAll(sender)
        }

        private fun execute(line: String, source: TestSource): Int? {
            return try {
                dispatcher.execute(line, source)
            } catch (failure: CommandSyntaxException) {
                val unknownCommand =
                    CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownCommand()
                val isForwarded = forwardsUnknownCommands && failure.type == unknownCommand

                if (!isForwarded) {
                    source.reports.add(failure)
                }
                null
            }
        }

        private fun messageOf(failure: CommandSyntaxException): Component {
            val message = failure.rawMessage

            return if (message is PlatformMessage) {
                message.component
            } else {
                Component.text(message.string)
            }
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
