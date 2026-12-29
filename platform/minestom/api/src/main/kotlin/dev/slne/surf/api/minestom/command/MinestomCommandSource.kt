package dev.slne.surf.api.minestom.command

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.surfBean
import net.minestom.server.command.CommandSender
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.Entity
import net.minestom.server.instance.Instance

/**
 * What a command line of the command DSL runs as: the source of its Brigadier nodes.
 *
 * Minestom has no `/execute`; a plugin changes a source with `copy` and runs a line with [execute].
 *
 * @property sender who issued the command; its permissions count
 * @property executor the entity the command runs as, or `null`, for example on the console
 * @property position where the command runs
 * @property instance the instance the command runs in, or `null` without one
 */
data class MinestomCommandSource(
    val sender: CommandSender,
    val executor: Entity?,
    val position: Pos,
    val instance: Instance?,
) {
    /**
     * The source of a line that [sender] issues: an entity runs it as itself, where it is, and any
     * other sender has no executor and stands at [Pos.ZERO].
     */
    constructor(sender: CommandSender) : this(
        sender = sender,
        executor = sender as? Entity,
        position = (sender as? Entity)?.position ?: Pos.ZERO,
        instance = (sender as? Entity)?.instance,
    )
}

/**
 * Runs [line], written without a slash, as a command of the command DSL with this source, on the
 * calling thread.
 *
 * No `PlayerCommandEvent` is called, and commands that are not of the DSL are unknown.
 *
 * @return the number of an `executesResult` executor, or 1 for any other
 * @throws CommandSyntaxException if the line cannot be parsed, or if an `executesResult` executor
 *   fails. A failure of `executes` goes to the [MinestomCommandSource.sender] instead.
 */
@Throws(CommandSyntaxException::class)
fun MinestomCommandSource.execute(line: String): Int {
    return MinestomCommandLines.instance.execute(this, line)
}

/**
 * Runs command lines of the command DSL.
 */
@InternalSurfApi
interface MinestomCommandLines {

    fun execute(source: MinestomCommandSource, line: String): Int

    /**
     * The instance of surf-api's root context.
     */
    @InternalSurfApi
    companion object {
        @InternalSurfApi
        val instance by surfBean<MinestomCommandLines>()
    }
}
