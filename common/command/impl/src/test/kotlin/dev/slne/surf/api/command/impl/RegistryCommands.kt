package dev.slne.surf.api.command.impl

import dev.slne.surf.api.command.CommandScope
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.impl.registration.CommandLabels
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

internal open class WarpCommand : SurfCommand<TestSender>("warp") {
    override fun CommandScope<TestSender>.define() {
        executes {}
    }
}

/**
 * Takes a label of [WarpCommand] as its alias.
 */
internal class TeleportCommand : SurfCommand<TestSender>("teleport", "warp") {
    override fun CommandScope<TestSender>.define() {
        executes {}
    }
}

internal fun emptyCommand(name: String, vararg aliases: String): SurfCommand<TestSender> {
    return command(name, *aliases) { executes {} }
}

internal fun registryOf(
    ownerName: String,
    labels: CommandLabels = CommandLabels(),
): OwnedCommandRegistry<TestSender> {
    return OwnedCommandRegistry(
        owner = CommandOwner(ownerName, CoroutineScope(Job())),
        senderType = TestSender::class.java,
        labels = labels,
    )
}

/**
 * Completes the registry and returns the names of its commands.
 */
internal fun OwnedCommandRegistry<TestSender>.completedNames(): List<String> {
    return complete().map { command -> command.name }
}
