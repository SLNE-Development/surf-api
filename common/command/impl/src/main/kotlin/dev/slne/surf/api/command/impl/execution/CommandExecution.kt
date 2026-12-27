package dev.slne.surf.api.command.impl.execution

import com.mojang.brigadier.context.CommandContext
import dev.slne.surf.api.command.impl.CommandInvoker
import dev.slne.surf.api.command.impl.CommandPlatform
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.internal.CommandExecutorDefinition
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience

/**
 * Runs an executor in the scope of the owner of its command.
 *
 * The run starts on the calling thread if that thread owns the source, and on the dispatcher of the
 * source otherwise. The arguments are resolved there, from left to right and against the source of
 * the context that Brigadier passes, which is the one after `/execute`. Then the executor runs.
 *
 * `executes` reports 1 whatever happens later. `executesResult` reports its number, or 1 if the
 * command has to change threads first. A failure of a run goes to Brigadier or to
 * [CommandPlatform.report], with the message of the platform. Anything else that a command throws
 * is logged and reaches the sender as a failed command. A cancelled run ends silently.
 *
 * Any thread may use an instance.
 */
@InternalSurfApi
class CommandExecution<Source, S : Audience>(
    private val platform: CommandPlatform<Source, S>,
) : CommandInvoker<Source, S> {
    private val failures = FailureReports(platform)

    override fun invoke(
        context: CommandContext<Source>,
        owner: CommandOwner,
        executor: CommandExecutorDefinition<S>,
    ): Int {
        return CommandRun(platform, failures, owner, context, executor).start()
    }
}
