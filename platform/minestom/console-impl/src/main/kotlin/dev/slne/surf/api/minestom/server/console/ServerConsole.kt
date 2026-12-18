package dev.slne.surf.api.minestom.server.console

import io.papermc.pearl.console.ConsoleKeys
import io.papermc.pearl.console.PearlConsole
import io.papermc.pearl.console.log4j.PearlConsoleAppender
import org.slf4j.LoggerFactory

/**
 * The console of a Minestom server, backed by a [PearlConsole].
 *
 * On a terminal, the console edits the line and keeps a history. Without one, such as in a hosting
 * panel or with `-Dterminal.jline=false`, it reads plain lines from standard input.
 *
 * [runCommand] runs on the console thread. [requestStop] runs on the console thread as well, when
 * Ctrl+C or Ctrl+D is pressed on an empty line; plain input that ends does not request a stop,
 * since a server started without standard input sees its end at once.
 */
internal class ServerConsole(
    runCommand: (command: String) -> Unit,
    requestStop: () -> Unit,
    private val threadName: String,
) {
    private val console = PearlConsole.builder()
        .logger(LoggerFactory.getLogger(ServerConsole::class.java))
        .commands { line ->
            val command = line.trim()

            if (command.isNotEmpty()) {
                runCommand(command)
            }
        }
        .terminal { terminal ->
            terminal.reader { builder ->
                val reader = builder.build()
                ConsoleKeys.bindKeypad(reader)

                reader
            }
            terminal.onInterrupt { line ->
                if (line.isEmpty()) {
                    requestStop()
                }
            }
            terminal.onEndOfFile(requestStop)
        }
        .build()

    /**
     * Routes the log output of the `PearlConsole` appenders through the console and starts reading
     * on a daemon thread.
     */
    fun start() {
        PearlConsoleAppender.attach(console)

        val thread = Thread(console::run, threadName)
        thread.isDaemon = true
        thread.start()
    }

    /**
     * Erases the prompt and stops running commands. Log output keeps printing until
     * `ConsoleShutdown.shutdown()` runs.
     */
    fun stopping() {
        console.stopping()
    }
}
