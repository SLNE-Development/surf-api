package dev.slne.surf.api.command.impl

import com.mojang.brigadier.context.CommandContext
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.internal.CommandExecutorDefinition
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience

/**
 * Runs the executor of a command line. A compiled node calls it on the thread on which Brigadier
 * executes the line.
 *
 * @param Source the source type of the platform's Brigadier nodes
 * @param S the sender type of the platform
 */
@InternalSurfApi
fun interface CommandInvoker<Source, S : Audience> {
    /**
     * Returns the result of the command line in [context]. Brigadier receives a
     * [com.mojang.brigadier.exceptions.CommandSyntaxException] that this function throws.
     *
     * @param owner the owner of the command
     * @param executor the executor of the line
     */
    fun invoke(
        context: CommandContext<Source>,
        owner: CommandOwner,
        executor: CommandExecutorDefinition<S>,
    ): Int
}
