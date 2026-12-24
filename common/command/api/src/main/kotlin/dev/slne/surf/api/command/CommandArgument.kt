package dev.slne.surf.api.command

/**
 * Handle of one argument in a command definition.
 *
 * The handle identifies the argument and never holds a value, because concurrent executions share
 * the definition. An execution reads the value through its context, as in `target()`.
 *
 * @param T the type of the value
 */
class CommandArgument<out T> internal constructor(
    /**
     * Name of the argument in the command line.
     */
    val name: String,
) {
    override fun toString(): String = "<$name>"
}
