package dev.slne.surf.microservice.runtime.command

import dev.slne.surf.api.common.util.logger
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.ansi.ANSIComponentSerializer

/**
 * Writes command output to the log: lines at info, errors at warning level.
 *
 * @param isColored whether the console is a terminal that shows colours
 */
internal class LoggingCommandOutput(
    private val isColored: () -> Boolean = { false },
) : CommandOutput {
    private val log = logger()

    override fun sendLine(message: Component) {
        log.atInfo()
            .log("%s", render(message))
    }

    override fun sendError(message: Component) {
        log.atWarning()
            .log("%s", render(message))
    }

    private fun render(message: Component): String {
        val colors = if (isColored()) ANSIComponentSerializer.ansi() else null

        return CommandText.render(message, colors)
    }
}
