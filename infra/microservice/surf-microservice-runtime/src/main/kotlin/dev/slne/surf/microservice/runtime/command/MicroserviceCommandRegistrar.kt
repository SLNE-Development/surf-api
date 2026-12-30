package dev.slne.surf.microservice.runtime.command

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.impl.CommandCompiler
import dev.slne.surf.api.command.impl.CommandInvoker
import dev.slne.surf.api.command.impl.execution.CommandExecution
import dev.slne.surf.api.command.impl.registration.CommandLabels
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.command.impl.suggestion.SuggestionRequests
import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.command.internal.translatedFailure
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.messages.adventure.buildText
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandSender
import dev.slne.surf.microservice.api.command.MicroserviceCommandSource
import kotlinx.coroutines.coroutineScope
import java.util.*
import java.util.concurrent.CompletableFuture

/**
 * What `help` shows about one command.
 *
 * @property usage the lines that run the command, its label included
 */
internal data class CommandHelp(
    val name: String,
    val aliases: List<String>,
    val description: String?,
    val usage: List<String>,
)

/**
 * The commands of a microservice, in one Brigadier dispatcher for the console and the command
 * socket.
 *
 * The [registry] takes commands until [publish], which offers them. Labels are unique ignoring
 * case, and a line runs under a label in any case. A line completes once every command it started
 * has completed, and cancelling its caller cancels them.
 *
 * Any thread may use it once [publish] returned.
 *
 * @param owner the owner of every command; suggestion providers run in its scope
 */
internal class MicroserviceCommandRegistrar(private val owner: CommandOwner) {
    private val log = logger()
    private val labels = CommandLabels(keyOf = { label -> label.lowercase(Locale.ENGLISH) })
    private val requests = SuggestionRequests()
    private val execution = CommandExecution(MicroserviceCommandPlatform)
    private val compiler = CommandCompiler(
        platform = MicroserviceCommandPlatform,
        invoker = invoker(),
        owner = owner,
        requests = requests,
    )
    private val dispatcher = CommandDispatcher<MicroserviceCommandSender>()
    private val published = ArrayList<SurfCommand<MicroserviceCommandSender>>()

    val registry = OwnedCommandRegistry(owner, MicroserviceCommandSender::class.java, labels)

    /**
     * Completes the [registry] and offers its commands, and each of [builtins] whose labels none of
     * them has.
     */
    fun publish(builtins: List<MicroserviceCommand>) {
        for (builtin in builtins) {
            val takenLabel = (listOf(builtin.name) + builtin.aliases).find(labels::isTaken)

            if (takenLabel == null) {
                registry.register(builtin)
            } else {
                log.atWarning()
                    .log(
                        "Built-in command '%s' is not offered: the label '%s' is taken",
                        builtin.name,
                        takenLabel,
                    )
            }
        }

        for (command in registry.complete()) {
            for (node in compiler.compile(command)) {
                dispatcher.root.addChild(node)
            }
            published.add(command)
        }
    }

    /**
     * Runs [line] as it was typed on the console.
     */
    suspend fun run(
        source: MicroserviceCommandSource,
        output: CommandOutput,
        line: String,
    ): CommandLine {
        return coroutineScope {
            val sender = CommandLine(source, this, output)
            dispatch(sender, line.trim())

            sender
        }
    }

    /**
     * Runs the command [label] with [arguments], each of which reaches the command unchanged. The
     * line fails if no command line can express that.
     */
    suspend fun run(
        source: MicroserviceCommandSource,
        output: CommandOutput,
        label: String,
        arguments: List<String>,
    ): CommandLine {
        return coroutineScope {
            val sender = CommandLine(source, this, output)
            val command = commandNamed(label, sender)

            if (command == null) {
                failUnknown(sender, label)
            } else {
                val line = commandLineOf(dispatcher, command, arguments, sender)

                if (line == null) {
                    failWith(sender, "/${command.name} cannot take these arguments unchanged.")
                } else {
                    dispatch(sender, line)
                }
            }

            sender
        }
    }

    /**
     * Runs [line] for [sender]. A command that suspends goes on in the scope of [sender].
     *
     * @return the result of the line, or `null` if no command takes it or it failed while Brigadier
     *   ran it
     */
    fun dispatch(sender: CommandLine, line: String): Int? {
        val label = line.substringBefore(' ')
        val command = commandNamed(label, sender)

        if (command == null) {
            failUnknown(sender, label)

            return null
        }

        return try {
            dispatcher.execute(command.name + line.substring(label.length), sender)
        } catch (failure: CommandSyntaxException) {
            MicroserviceCommandPlatform.report(sender, failure)

            null
        } catch (exception: Exception) {
            log.atSevere()
                .withCause(exception)
                .log("The command line '%s' failed.", line)
            val failure = translatedFailure(CommandFailureKey.FAILED)
            MicroserviceCommandPlatform.report(sender, failure)

            null
        }
    }

    /**
     * Returns the suggestions for the end of [typed].
     */
    fun suggest(sender: MicroserviceCommandSender, typed: String): CompletableFuture<Suggestions> {
        val label = typed.substringBefore(' ')
        val command = commandNamed(label, sender)
        val line = if (command != null && label.length < typed.length) {
            command.name + typed.substring(label.length)
        } else {
            typed
        }

        return dispatcher.getCompletionSuggestions(dispatcher.parse(line, sender))
    }

    fun cancelSuggestions(sender: MicroserviceCommandSender) {
        requests.cancelAll(MicroserviceCommandPlatform.requestKey(sender))
    }

    /**
     * Returns the commands that [sender] can use, sorted by name.
     */
    fun help(sender: MicroserviceCommandSender): List<CommandHelp> {
        val help = ArrayList<CommandHelp>()

        for (command in published) {
            val node = commandNamed(command.name, sender) ?: continue
            val usage = dispatcher.getAllUsage(node, sender, true)

            help += CommandHelp(
                name = command.name,
                aliases = command.aliases,
                description = command.definition.description,
                usage = usage.map { arguments -> "${node.name} $arguments".trimEnd() },
            )
        }
        help.sortBy { entry -> entry.name.lowercase() }

        return help
    }

    /**
     * Runs an executor in the scope of its line, so that the line waits for it.
     */
    private fun invoker(): CommandInvoker<MicroserviceCommandSender, MicroserviceCommandSender> {
        return CommandInvoker { context, _, executor ->
            val line = context.source as CommandLine

            execution.invoke(context, CommandOwner(owner.name, line.scope), executor)
        }
    }

    private fun commandNamed(
        label: String,
        sender: MicroserviceCommandSender,
    ): CommandNode<MicroserviceCommandSender>? {
        return dispatcher.root.children.find { node ->
            node.name.equals(label, ignoreCase = true) && node.canUse(sender)
        }
    }

    private fun failUnknown(sender: CommandLine, label: String) {
        failWith(sender, "Unknown command '$label'. Type 'help' for a list of commands.")
    }

    private fun failWith(sender: CommandLine, text: String) {
        val message = buildText {
            appendErrorPrefix()
            error(text)
        }

        sender.sendFailure(message)
    }
}
