package dev.slne.surf.microservice.runtime.command

import net.kyori.adventure.text.Component
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Records the output of command lines as plain text, as a reader without a terminal sees it.
 */
internal class RecordingCommandOutput : CommandOutput {
    val lines = CopyOnWriteArrayList<String>()
    val errors = CopyOnWriteArrayList<String>()

    override fun sendLine(message: Component) {
        lines += CommandText.render(message, colors = null)
    }

    override fun sendError(message: Component) {
        errors += CommandText.render(message, colors = null)
    }
}
