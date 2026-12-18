package dev.slne.surf.microservice.runtime.command.console

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.microservice.api.command.MicroserviceCommandSource
import dev.slne.surf.microservice.runtime.command.LoggingCommandOutput
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandDispatcher
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandResult
import io.papermc.pearl.console.ConsoleKeys
import io.papermc.pearl.console.PearlConsole
import io.papermc.pearl.console.log4j.PearlConsoleAppender
import kotlinx.coroutines.*
import org.slf4j.LoggerFactory
import kotlin.time.Duration

/**
 * Runs every non-blank line that a [PearlConsole] reads as a command and logs its output. A command
 * that fails with an uncaught throwable does not stop the listener.
 *
 * On a terminal, the console completes command labels, keeps a history and requests the shutdown
 * on Ctrl+C or Ctrl+D at an empty line. Without a terminal, such as in a container, it reads plain
 * lines from standard input, and the end of that input does not request the shutdown. The log
 * output of the `PearlConsole` appender prints above the prompt.
 *
 * Reading blocks a thread of [Dispatchers.IO] that cancellation cannot interrupt. It ends with the
 * end of the input or the process. Commands therefore run outside the reader coroutine, so [stop]
 * can wait for them without waiting for the reader.
 *
 * [start] and [stop] must not run concurrently. [stop] cancels the reader and all running commands
 * and waits up to [stopTimeout] for the commands to finish.
 */
internal class MicroserviceConsoleListener(
    private val dispatcher: MicroserviceCommandDispatcher,
    private val requestShutdown: () -> Unit,
    private val stopTimeout: Duration,
) {
    private val log = logger()

    private var reader: Job? = null
    private var commands: CompletableJob? = null
    private var console: PearlConsole? = null

    fun start(scope: CoroutineScope) {
        check(reader == null) { "The microservice console listener is already running." }

        val commandJob = SupervisorJob(scope.coroutineContext.job)
        commands = commandJob

        val commandScope = CoroutineScope(scope.coroutineContext + commandJob + Dispatchers.Default)
        val console = buildConsole(commandScope)
        this.console = console
        PearlConsoleAppender.attach(console)

        reader = scope.launch(Dispatchers.IO + CoroutineName("MicroserviceConsoleListener")) {
            console.run()
        }
    }

    suspend fun stop() {
        console?.stopping()
        console = null

        reader?.cancel()
        reader = null

        val commandJob = commands ?: return

        commands = null
        commandJob.cancel()
        withTimeoutOrNull(stopTimeout) {
            commandJob.join()
        } ?: log.atWarning()
            .log("Console commands did not finish within %s after cancellation.", stopTimeout)
    }

    private fun buildConsole(commandScope: CoroutineScope): PearlConsole {
        return PearlConsole.builder()
            .logger(LoggerFactory.getLogger(MicroserviceConsoleListener::class.java))
            .commands { line ->
                if (line.isNotBlank()) {
                    commandScope.launch(CoroutineName("MicroserviceConsoleCommand")) {
                        execute(line)
                    }
                }
            }
            .terminal { terminal ->
                terminal.reader { builder ->
                    val reader = builder.completer(MicroserviceCommandCompleter(dispatcher)).build()
                    ConsoleKeys.bindKeypad(reader)

                    reader
                }
                terminal.onInterrupt { line ->
                    if (line.isEmpty()) {
                        requestShutdown()
                    }
                }
                terminal.onEndOfFile(requestShutdown)
            }
            .build()
    }

    private suspend fun execute(line: String) {
        val dispatch = dispatcher.dispatch(
            line,
            MicroserviceCommandSource.CONSOLE,
            LoggingCommandOutput,
        )

        val result = dispatch.result

        if (result is MicroserviceCommandResult.Failure) {
            LoggingCommandOutput.sendError(result.message)
        }

        if (dispatch.shutdownRequested) {
            requestShutdown()
        }
    }
}
