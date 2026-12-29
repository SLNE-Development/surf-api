package dev.slne.surf.api.command.impl.execution

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.impl.CommandPlatform
import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.command.internal.ComponentMessage
import dev.slne.surf.api.command.internal.translatedFailure
import dev.slne.surf.api.common.util.logger

private val log = logger()

/**
 * Makes the failures that a run hands to Brigadier or to the reporter of its platform.
 */
internal class FailureReports<Source>(private val platform: CommandPlatform<Source, *>) {
    /**
     * Logs [error], which ended the command line [line] of [ownerName], and returns the failure
     * that stands for it for the sender of [source].
     */
    fun unexpected(
        error: Throwable,
        source: Source,
        ownerName: String,
        line: String,
    ): CommandSyntaxException {
        log.atSevere()
            .withCause(error)
            .log("The command line '%s' of %s failed.", line, ownerName)

        return forPlatform(translatedFailure(CommandFailureKey.FAILED), source)
    }

    /**
     * Returns [failure] with the message of the platform for the sender of [source] if it carries a
     * component, and [failure] itself otherwise.
     */
    fun forPlatform(failure: CommandSyntaxException, source: Source): CommandSyntaxException {
        val message = failure.rawMessage as? ComponentMessage ?: return failure
        val shown = platform.failureMessageFor(source, message.asComponent())

        return CommandSyntaxException(
            failure.type,
            platform.toMessage(shown),
            failure.input,
            failure.cursor,
        )
    }
}
