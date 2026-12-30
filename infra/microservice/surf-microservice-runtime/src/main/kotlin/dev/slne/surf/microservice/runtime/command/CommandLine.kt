package dev.slne.surf.microservice.runtime.command

import dev.slne.surf.microservice.api.command.MicroserviceCommandSender
import dev.slne.surf.microservice.api.command.MicroserviceCommandSource
import kotlinx.coroutines.CoroutineScope
import net.kyori.adventure.text.Component

/**
 * Prints the messages of command lines, on the console or to a connection of `microservicectl`.
 */
internal interface CommandOutput {
    fun sendLine(message: Component)

    fun sendError(message: Component)
}

/**
 * The sender of a command line, which is the source of its Brigadier nodes as well.
 *
 * @property scope the scope that the commands of the line run in
 */
internal open class CommandLine(
    override val source: MicroserviceCommandSource,
    val scope: CoroutineScope,
    private val output: CommandOutput,
) : MicroserviceCommandSender {
    @Volatile
    var isFailed = false
        private set

    @Volatile
    var isShutdownRequested = false
        private set

    override fun sendMessage(message: Component) {
        output.sendLine(message)
    }

    /**
     * Sends [message] as an error and marks the line as failed.
     */
    fun sendFailure(message: Component) {
        isFailed = true
        output.sendError(message)
    }

    override fun requestShutdown() {
        isShutdownRequested = true
    }
}
