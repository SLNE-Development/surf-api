package dev.slne.surf.api.command

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.io.Serial

/**
 * Thrown for a mistake in the definition of a command, when the command is defined: at the latest
 * when it is registered.
 *
 * The message names the wrong path, such as `/warp <name>`. An optional argument stands in square
 * brackets in the path. Any other exception that the definition throws is the [cause] of one that
 * names the command.
 */
class CommandDefinitionException @InternalSurfApi constructor(
    path: String,
    problem: String,
    cause: Throwable?,
) : IllegalStateException("Command '$path': $problem", cause) {

    private companion object {
        @Serial
        private const val serialVersionUID: Long = 6318045927730114852L
    }
}
