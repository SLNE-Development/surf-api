package dev.slne.surf.api.command.impl.registration

import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.shared.api.util.InternalSurfApi

/**
 * The labels that are taken on one dispatcher.
 *
 * Brigadier merges two commands of one label into a node with the requirement of the first and the
 * executor of the second, so each label belongs to one command. A platform passes one instance to
 * all registries whose commands reach the same dispatcher.
 *
 * Any thread may use it.
 *
 * @param keyOf returns what the dispatcher tells labels apart by; two labels with one key are one
 *   label
 */
@InternalSurfApi
class CommandLabels(private val keyOf: (label: String) -> String = { label -> label }) {
    private val holders = HashMap<String, String>()

    /**
     * Gives [command] of the owner [ownerName] all of its labels.
     *
     * @throws CommandDefinitionException if the definition of [command] is wrong, if one of its
     *   labels is empty or holds whitespace, or if one is taken; it gets none of them then
     */
    @Synchronized
    internal fun take(command: NamedCommand<*>, ownerName: String) {
        val labels = command.labels

        for (label in labels) {
            // Brigadier ends the name of a command at the first space.
            if (label.isEmpty() || label.any { char -> char.isWhitespace() }) {
                throw CommandDefinitionException(
                    path = "/${command.command.name}",
                    problem = "the label '$label' of $command is empty or holds whitespace",
                    cause = null,
                )
            }

            val holder = holders[keyOf(label)] ?: continue
            throw CommandDefinitionException(
                path = "/${command.command.name}",
                problem = "the label '$label' of $command is already taken by $holder",
                cause = null,
            )
        }

        for (label in labels) {
            holders[keyOf(label)] = "$command of $ownerName"
        }
    }
}
