package dev.slne.surf.api.minestom.server.impl.command

import dev.slne.surf.api.minestom.command.CommandPath
import dev.slne.surf.api.minestom.command.argument.ArgumentDefinition
import dev.slne.surf.api.minestom.permission.hasPermission
import net.minestom.server.command.CommandSender

internal data class AccumulatedConditions(
    val permissions: Set<String> = emptySet(),
    val requirements: List<(CommandSender) -> Boolean> = emptyList(),
) {
    val isEmpty: Boolean
        get() = permissions.isEmpty() && requirements.isEmpty()
}

internal class MinestomConditions {
    /**
     * Every permission and requirement that [arguments] declare, in order.
     */
    fun ofArguments(arguments: List<ArgumentDefinition<*>>): AccumulatedConditions {
        val permissions = LinkedHashSet<String>()
        val requirements = ArrayList<(CommandSender) -> Boolean>()

        for (argument in arguments) {
            permissions += argument.permissions
            requirements += argument.requirements
        }

        return AccumulatedConditions(permissions = permissions, requirements = requirements)
    }

    fun commonForPaths(paths: List<CommandPath>): AccumulatedConditions {
        val first = paths.firstOrNull() ?: return AccumulatedConditions()

        val permissions = LinkedHashSet<String>(first.permissions.size)

        for (permission in first.permissions) {
            if (paths.all { path -> permission in path.permissions }) {
                permissions += permission
            }
        }

        val requirements = ArrayList<(CommandSender) -> Boolean>(first.requirements.size)

        for (requirement in first.requirements) {
            if (
                paths.all { path ->
                    path.requirements.any { candidate ->
                        candidate === requirement
                    }
                }
            ) {
                requirements += requirement
            }
        }

        return AccumulatedConditions(
            permissions = permissions,
            requirements = requirements,
        )
    }

    fun canUse(
        sender: CommandSender,
        permissions: Set<String>,
        requirements: List<(CommandSender) -> Boolean>,
    ): Boolean {
        return permissions.all(sender::hasPermission) &&
            requirements.all { requirement -> requirement(sender) }
    }

    fun canUse(sender: CommandSender, conditions: AccumulatedConditions): Boolean {
        return canUse(sender, conditions.permissions, conditions.requirements)
    }

    /**
     * Whether [sender] passes at least one of the [alternatives], which are the conditions of the
     * paths that share one node.
     */
    fun canUseAny(sender: CommandSender, alternatives: Collection<AccumulatedConditions>): Boolean {
        return alternatives.any { alternative -> canUse(sender, alternative) }
    }
}
