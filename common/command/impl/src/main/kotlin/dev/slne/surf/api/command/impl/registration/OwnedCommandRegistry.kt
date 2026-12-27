package dev.slne.surf.api.command.impl.registration

import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.SurfCommandRegistry
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience

/**
 * The [SurfCommandRegistry] of one [owner].
 *
 * It collects commands while the owner starts. Once the enable of the owner has succeeded, the
 * platform calls [complete] and offers the commands, so a failed enable leaves none behind.
 *
 * Any thread may use it.
 *
 * @property senderType the sender type of the platform
 * @param labels the labels of the dispatcher that the platform adds the commands to
 */
@InternalSurfApi
class OwnedCommandRegistry<S : Audience>(
    val owner: CommandOwner,
    val senderType: Class<S>,
    private val labels: CommandLabels,
) : SurfCommandRegistry<S> {
    private val commands = ArrayList<SurfCommand<S>>()
    private var isComplete = false

    override fun register(command: SurfCommand<in S>) {
        val className = command.javaClass.name.substringAfterLast('.')

        add(NamedCommand(command, origin = className))
    }

    /**
     * Registers the command of [named].
     *
     * @throws dev.slne.surf.api.command.CommandDefinitionException if its definition is wrong or
     *   one of its labels is taken
     * @throws IllegalStateException after [complete]
     */
    @Synchronized
    internal fun add(named: NamedCommand<S>) {
        check(!isComplete) {
            "The command /${named.command.name} cannot be registered after the enable phase of " +
                    "${owner.name}; declare it at startup and switch it with requires { }."
        }

        labels.take(named, owner.name)
        commands += named.command
    }

    /**
     * Ends the registration and returns the registered commands in their order.
     */
    @Synchronized
    fun complete(): List<SurfCommand<S>> {
        isComplete = true

        return commands
    }
}

/**
 * A command to register.
 *
 * @param origin tells in a message where the command comes from
 */
internal class NamedCommand<S : Audience>(command: SurfCommand<in S>, private val origin: String) {
    /**
     * The command as one of [S]: it only consumes senders, so one of a wider sender type takes
     * every [S].
     */
    @Suppress("UNCHECKED_CAST")
    val command = command as SurfCommand<S>

    /**
     * The name and the aliases. Reading them defines the command.
     *
     * @throws dev.slne.surf.api.command.CommandDefinitionException if the definition is wrong
     */
    val labels: List<String> get() = command.definition.root.names

    override fun toString(): String = "/${command.name} ($origin)"
}
