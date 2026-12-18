package dev.slne.surf.api.minestom.server.console

import dev.slne.surf.api.minestom.server.*
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.minestom.server.MinecraftServer
import net.minestom.server.command.CommandManager

/**
 * Configures [withConsole].
 */
@SurfMinestomServerDsl
class ConsoleFeatureBuilder internal constructor() {

    /**
     * The name of the thread reading the console.
     */
    var threadName: String = "surf-minestom-console"

    /**
     * Runs on the console thread when the console asks the server to stop: Ctrl+C or Ctrl+D on an
     * empty line of a terminal, or the line `stop` while no command of that name is registered.
     * Input that ends without a terminal does not ask.
     *
     * Calls [exitFlushingLogs] by default: stops the server with [SurfMinestomServer.stop], which
     * also runs its shutdown actions, flushes the logs and exits the process. The console thread is
     * no tick thread, so it may block; this also works when the api is already stopped.
     *
     * Setting it replaces the default stop; to run code after the stop instead, add a hook with
     * [SurfMinestomServerBuilder.onShutdown].
     */
    var onInterrupt: () -> Unit = { exitFlushingLogs(0) }
}

/**
 * Reads commands from the terminal and runs them as the console, with line editing and history.
 * Without a terminal, it reads plain lines.
 *
 * Commands reach Minestom's command manager, so CommandAPI commands work as well. For colored
 * output that does not interleave with the input line, log through the `PearlConsole` appender of
 * pearl, e.g. with a `log4j2.xml` such as:
 *
 * ```
 * <Configuration shutdownHook="disable">
 *     <Appenders>
 *         <PearlConsole name="Console">
 *             <PatternLayout pattern="%pearlHighlight{[%d{HH:mm:ss} %level]: %msg%n%xEx}"/>
 *         </PearlConsole>
 *     </Appenders>
 * </Configuration>
 * ```
 *
 * Log files use `%pearlStripAnsi{...}` instead. A JLine terminal provider, `jline-terminal-ffm`,
 * comes with the feature; the JVM needs `--enable-native-access=ALL-UNNAMED` to let it call native
 * code. The server jar of the Gradle plugin sets this in its manifest.
 *
 * The server's own shutdown hook calls `ConsoleShutdown.shutdown()` once the server has stopped,
 * which stops Log4j and restores the terminal.
 */
@InternalSurfApi
class ConsoleFeature internal constructor(
    private val settings: ConsoleFeatureBuilder,
) : SurfMinestomFeature {

    override val id: String = ID

    @Volatile
    private var console: ServerConsole? = null

    override fun enable(api: SurfMinestomServer) {
        val console = ServerConsole(
            runCommand = ::runCommand,
            requestStop = settings.onInterrupt,
            threadName = settings.threadName,
        )
        this.console = console

        console.start()
    }

    override fun disable(api: SurfMinestomServer) {
        console?.stopping()
        console = null
    }

    private fun runCommand(command: String) {
        runCommand(MinecraftServer.getCommandManager(), command)
    }

    internal fun runCommand(commandManager: CommandManager, command: String) {
        if (command == STOP_COMMAND && commandManager.getCommand(STOP_COMMAND) == null) {
            settings.onInterrupt()
            return
        }

        commandManager.execute(commandManager.consoleSender, command)
    }

    @InternalSurfApi
    companion object {
        const val ID = "console"
        private const val STOP_COMMAND = "stop"
    }
}

/**
 * Reads commands from the terminal and runs them as the console.
 *
 * @see ConsoleFeature
 */
fun SurfMinestomServerBuilder.withConsole(block: ConsoleFeatureBuilder.() -> Unit = {}) {
    install(ConsoleFeature(ConsoleFeatureBuilder().apply(block)))
}
