package dev.slne.surf.microservice.runtime.command.console

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.microservice.api.command.MicroserviceCommandSource
import dev.slne.surf.microservice.runtime.command.CommandLine
import dev.slne.surf.microservice.runtime.command.LoggingCommandOutput
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandRegistrar
import io.papermc.pearl.console.ConsoleKeys
import io.papermc.pearl.console.PearlConsole
import io.papermc.pearl.console.log4j.PearlConsoleAppender
import kotlinx.coroutines.*
import org.jline.reader.Completer
import org.jline.reader.LineReader
import org.jline.reader.LineReaderBuilder
import org.jline.reader.impl.DefaultParser
import org.jline.terminal.Terminal
import org.slf4j.LoggerFactory
import kotlin.time.Duration

/**
 * Runs every non-blank line that a [PearlConsole] reads as a command and logs its output. A command
 * that fails with an uncaught throwable does not stop the listener.
 *
 * On a terminal, the console completes labels and arguments with the suggestions of the commands,
 * keeps a history and requests the shutdown on Ctrl+C or Ctrl+D at an empty line. Without a
 * terminal, such as in a container, it reads plain lines from standard input, and the end of that
 * input does not request the shutdown. The log output of the `PearlConsole` appender prints above
 * the prompt.
 *
 * Reading blocks a thread of [Dispatchers.IO] that cancellation cannot interrupt. It ends with the
 * end of the input or the process. Commands therefore run outside the reader coroutine, so [stop]
 * can wait for them without waiting for the reader.
 *
 * [start] and [stop] must not run concurrently. [stop] cancels the reader and all running commands
 * and waits up to [stopTimeout] for the commands to finish.
 */
internal class MicroserviceConsoleListener(
    private val commands: MicroserviceCommandRegistrar,
    private val requestShutdown: () -> Unit,
    private val stopTimeout: Duration,
) {
    private val log = logger()

    @Volatile
    private var isColored = false
    private val output = LoggingCommandOutput { isColored }

    private var reader: Job? = null
    private var commandJob: CompletableJob? = null
    private var console: PearlConsole? = null
    private var completionSender: CommandLine? = null

    fun start(scope: CoroutineScope) {
        check(reader == null) { "The microservice console listener is already running." }

        val commandJob = SupervisorJob(scope.coroutineContext.job)
        this.commandJob = commandJob

        val commandScope = CoroutineScope(scope.coroutineContext + commandJob + Dispatchers.Default)
        val completionSender = CommandLine(MicroserviceCommandSource.CONSOLE, commandScope, output)
        this.completionSender = completionSender

        val console = buildConsole(commandScope, completionSender)
        this.console = console
        PearlConsoleAppender.attach(console)

        reader = scope.launch(Dispatchers.IO + CoroutineName("MicroserviceConsoleListener")) {
            console.run()
        }
    }

    suspend fun stop() {
        val sender = completionSender
        if (sender != null) {
            completionSender = null
            commands.cancelSuggestions(sender)
        }

        console?.stopping()
        console = null

        reader?.cancel()
        reader = null

        val commandJob = commandJob ?: return

        this.commandJob = null
        commandJob.cancel()
        withTimeoutOrNull(stopTimeout) {
            commandJob.join()
        } ?: log.atWarning()
            .log("Console commands did not finish within %s after cancellation.", stopTimeout)
    }

    private fun buildConsole(
        commandScope: CoroutineScope,
        completionSender: CommandLine,
    ): PearlConsole {
        val completer = MicroserviceCommandCompleter(commands, completionSender)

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
                    val reader = consoleLineReader(builder, completer)
                    isColored = !reader.terminal.type.startsWith(Terminal.TYPE_DUMB)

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
        val executed = commands.run(MicroserviceCommandSource.CONSOLE, output, line)

        if (executed.isShutdownRequested) {
            requestShutdown()
        }
    }
}

/**
 * Builds the line reader of the console. It splits a line at spaces only, as Brigadier does, so a
 * completion replaces the word at the cursor and typed quotes stay in the line. A line is read as
 * it is typed, without history expansion of `!`.
 *
 * The escape characters of the parser are empty rather than `null`: with `null`, JLine puts single
 * quotes around a completion that holds a space.
 */
internal fun consoleLineReader(builder: LineReaderBuilder, completer: Completer): LineReader {
    val parser = DefaultParser()
        .quoteChars(null)
        .escapeChars(charArrayOf())
    val reader = builder
        .parser(parser)
        .completer(completer)
        .option(LineReader.Option.CASE_INSENSITIVE, true)
        .option(LineReader.Option.DISABLE_EVENT_EXPANSION, true)
        .build()
    ConsoleKeys.bindKeypad(reader)

    return reader
}
