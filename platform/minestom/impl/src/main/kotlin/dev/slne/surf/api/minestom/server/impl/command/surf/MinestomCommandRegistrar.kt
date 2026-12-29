package dev.slne.surf.api.minestom.server.impl.command.surf

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.ParseResults
import com.mojang.brigadier.StringReader
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.impl.CommandCompiler
import dev.slne.surf.api.command.impl.execution.CommandExecution
import dev.slne.surf.api.command.impl.registration.CommandLabels
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.command.impl.suggestion.SuggestionRequests
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.minestom.command.MinestomCommandLines
import dev.slne.surf.api.minestom.command.MinestomCommandRegistry
import dev.slne.surf.api.minestom.command.MinestomCommandSource
import dev.slne.surf.api.minestom.server.impl.command.MinestomCommandAPIPlatform
import dev.slne.surf.api.minestom.server.impl.command.brigadier.reportSyntaxFailure
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import kotlinx.coroutines.CoroutineScope
import net.minestom.server.MinecraftServer
import net.minestom.server.command.CommandSender
import net.minestom.server.entity.Player
import net.minestom.server.network.packet.server.play.DeclareCommandsPacket
import java.util.*
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The commands of the DSL on this server, in a Brigadier dispatcher of their own beside the one of
 * the CommandAPI.
 *
 * An owner hands its registry over once its enable succeeded. Publishing builds a new dispatcher,
 * so a line that is parsed at the same time reads the previous one. A label is unique across this
 * dispatcher, the CommandAPI and Minestom's commands, ignoring case.
 *
 * Any thread may use it.
 *
 * @param scope the scope of the commands of the server's own code
 * @param isServerBound whether the server accepts connections
 */
@InternalSurfApi
class MinestomCommandRegistrar(
    private val scope: CoroutineScope,
    private val isServerBound: () -> Boolean = MinecraftServer::isStarted,
) : MinestomCommandLines {
    private val labels = CommandLabels(
        keyOf = { label -> label.lowercase(Locale.ENGLISH) },
        holderElsewhere = ::holderOutsideTheDsl,
    )
    private val invoker = CommandExecution(MinestomCommandPlatform)
    private val lock = ReentrantLock()

    /**
     * Offers every published command. It is never changed, but replaced under [lock].
     */
    @Volatile
    private var dispatcher = CommandDispatcher<MinestomCommandSource>()

    private val log = logger()

    /**
     * The pending suggestion requests of all commands.
     */
    internal val requests = SuggestionRequests()

    /**
     * The registry of the server's own code. It offers a command at once and takes none after the
     * server was bound.
     */
    val serverCommands: MinestomCommandRegistry = object : MinestomCommandRegistry {
        override fun register(command: SurfCommand<in CommandSender>) {
            check(!isServerBound()) {
                "The command /${command.name} cannot be registered after the server was bound."
            }

            val registry = registryFor("the server", scope)
            registry.register(command)
            publish(registry)
        }
    }

    /**
     * Returns a new registry for the commands of [ownerName], which run in [scope].
     */
    fun registryFor(ownerName: String, scope: CoroutineScope): OwnedCommandRegistry<CommandSender> {
        return OwnedCommandRegistry(
            owner = CommandOwner(ownerName, scope),
            senderType = CommandSender::class.java,
            labels = labels,
        )
    }

    /**
     * Completes [registry] and offers its commands. A command that cannot be compiled is logged and
     * leaves the others.
     */
    fun publish(registry: OwnedCommandRegistry<CommandSender>) {
        val commands = registry.complete()
        if (commands.isEmpty()) return

        val compiler = CommandCompiler(
            platform = MinestomCommandPlatform,
            invoker = invoker,
            owner = registry.owner,
            requests = requests,
        )
        val nodes = ArrayList<CommandNode<MinestomCommandSource>>()
        for (command in commands) {
            try {
                nodes += compiler.compile(command)
            } catch (exception: Exception) {
                log.atSevere()
                    .withCause(exception)
                    .log("Failed to register /%s of %s", command.name, registry.owner.name)
            }
        }

        lock.withLock {
            val next = CommandDispatcher<MinestomCommandSource>()
            for (node in dispatcher.root.children + nodes) {
                next.root.addChild(node)
            }

            dispatcher = next
        }
    }

    /**
     * Returns whether a command of the DSL holds [label], published or not.
     */
    internal fun owns(label: String): Boolean = labels.isTaken(label)

    override fun execute(source: MinestomCommandSource, line: String): Int {
        val current = dispatcher

        return current.execute(current.withPublishedLabel(line), source)
    }

    /**
     * Runs [line] like [execute], but reports a failure to the sender, a syntax failure in
     * vanilla's layout.
     *
     * @return the result of the line, or `null` if it failed
     */
    internal fun dispatch(source: MinestomCommandSource, line: String): Int? {
        return try {
            execute(source, line)
        } catch (failure: CommandSyntaxException) {
            if (failure.cursor < 0) {
                MinestomCommandPlatform.report(source, failure)
            } else {
                reportSyntaxFailure(source.sender, line, failure)
            }

            null
        }
    }

    internal fun parse(
        line: StringReader,
        source: MinestomCommandSource,
    ): ParseResults<MinestomCommandSource> {
        val current = dispatcher
        val reader = StringReader(current.withPublishedLabel(line.string, start = line.cursor))
        reader.cursor = line.cursor

        return current.parse(reader, source)
    }

    /**
     * Returns [packet] with the commands that [player] may use.
     */
    internal fun declare(packet: DeclareCommandsPacket, player: Player): DeclareCommandsPacket {
        return ClientTreeMerger.merge(
            original = packet,
            commands = dispatcher.root.children,
            source = MinestomCommandSource(player),
        )
    }

    /**
     * Returns [line] with the label at [start] spelled as it is published, so that it runs in any
     * case. Every other character keeps its position.
     */
    private fun CommandDispatcher<MinestomCommandSource>.withPublishedLabel(
        line: String,
        start: Int = 0,
    ): String {
        val space = line.indexOf(' ', start)
        val end = if (space < 0) line.length else space
        val typed = line.substring(start, end)
        if (root.getChild(typed) != null) return line

        val command = root.children.find { node -> node.name.equals(typed, ignoreCase = true) }
            ?: return line

        return line.replaceRange(start, end, command.name)
    }

    private fun holderOutsideTheDsl(label: String): String? {
        return when {
            MinestomCommandAPIPlatform.activeOwnership()?.contains(label) == true ->
                "a CommandAPI command"

            MinecraftServer.getCommandManager().getCommand(label) != null -> "a Minestom command"
            else -> null
        }
    }

    internal companion object {
        /**
         * The registrar whose commands the running server handles, or `null` without one.
         */
        @Volatile
        var active: MinestomCommandRegistrar? = null
    }
}
