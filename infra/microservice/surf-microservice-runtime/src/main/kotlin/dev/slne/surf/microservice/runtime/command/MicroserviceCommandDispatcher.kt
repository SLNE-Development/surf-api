package dev.slne.surf.microservice.runtime.command

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.microservice.api.command.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs command invocations against the commands that [findCommand] resolves.
 *
 * A [MicroserviceCommandException] becomes a [MicroserviceCommandResult.Failure] with its message.
 * Any other exception or error, except a [VirtualMachineError], is logged with its stack trace and
 * reported as a failure, so the caller always receives a response. A [CancellationException]
 * propagates only if the calling coroutine was cancelled. One thrown by the command itself, such as
 * a timeout, is a failure. An invocation completes after all coroutines it started in its context.
 *
 * The console passes whole lines, which the first [dispatch] overload splits. The command socket
 * receives the arguments already split by `microservicectl` and uses the second overload, so the
 * quoting rules of the console do not apply there.
 */
internal class MicroserviceCommandDispatcher(
    private val listCommands: () -> List<MicroserviceCommand> = MicroserviceCommands::all,
    private val findCommand: (label: String) -> MicroserviceCommand? = MicroserviceCommands::find,
) {
    private val log = logger()

    /**
     * Returns the name and every alias of each command, in registration order.
     */
    fun labels(): List<String> {
        return listCommands().flatMap { command -> listOf(command.name) + command.aliases }
    }

    /**
     * Tokenizes [line] with [CommandLineTokenizer] and runs the command it names.
     */
    suspend fun dispatch(
        line: String,
        source: MicroserviceCommandSource,
        output: MicroserviceCommandOutput,
    ): CommandDispatch {
        val tokens = try {
            CommandLineTokenizer.tokenize(line)
        } catch (exception: CommandLineSyntaxException) {
            return failed(exception.message.orEmpty())
        }

        if (tokens.isEmpty()) {
            return failed("No command was specified. $HELP_HINT")
        }

        return dispatch(tokens.first(), tokens.drop(1), source, output)
    }

    /**
     * Runs the command that [label] selects with [args].
     *
     * An unknown [label] yields a failure.
     */
    suspend fun dispatch(
        label: String,
        args: List<String>,
        source: MicroserviceCommandSource,
        output: MicroserviceCommandOutput,
    ): CommandDispatch {
        val command = findCommand(label) ?: return failed("Unknown command '$label'. $HELP_HINT")

        val shutdownRequested = AtomicBoolean()

        val result = try {
            execute(command, args, source, output) { shutdownRequested.set(true) }
            MicroserviceCommandResult.Success
        } catch (exception: MicroserviceCommandException) {
            MicroserviceCommandResult.Failure(exception.message)
        } catch (error: VirtualMachineError) {
            throw error
        } catch (exception: Throwable) {
            if (exception is CancellationException) {
                currentCoroutineContext().ensureActive()
            }

            val message =
                "Command '${command.name}' failed: ${exception.message ?: exception.javaClass.name}"
            log.atSevere()
                .withCause(exception)
                .log("%s", message)
            MicroserviceCommandResult.Failure(message)
        }

        return CommandDispatch(result, shutdownRequested.get())
    }

    private suspend fun execute(
        command: MicroserviceCommand,
        args: List<String>,
        source: MicroserviceCommandSource,
        output: MicroserviceCommandOutput,
        requestShutdown: () -> Unit,
    ) {
        coroutineScope {
            val context = MicroserviceCommandContext(
                coroutineContext,
                source,
                output,
                requestShutdown,
            )
            with(command) { context.execute(args) }
        }
    }

    private fun failed(message: String): CommandDispatch {
        return CommandDispatch(MicroserviceCommandResult.Failure(message), false)
    }

    private companion object {
        const val HELP_HINT = "Type 'help' for a list of commands."
    }
}
