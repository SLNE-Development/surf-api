package dev.slne.surf.api.command

import dev.slne.surf.api.command.internal.CommandDefinition
import dev.slne.surf.api.command.internal.NodeDraft
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience

/**
 * A command: its labels and the lines that can follow them.
 *
 * A subclass declares the lines in [define]; [command] returns a command without a class of its
 * own. The command is defined when surf-api first needs it, at the latest when it is registered,
 * so [define] can read the properties of its class. The definition never changes and holds no
 * values of an execution, so any thread can share the command.
 *
 * A mistake in the definition throws a [CommandDefinitionException] at that point, which fails the
 * start of the owner that registers the command.
 *
 * ```kotlin
 * class WarpCommand(private val warps: WarpService) : SurfCommand<Audience>("warp") {
 *     override fun CommandScope<Audience>.define() {
 *         val name = argument("name", word())
 *
 *         executes { warps.teleport(sender, name()) }
 *     }
 * }
 * ```
 *
 * @param S the sender type of the platform; [Audience] for a command that works on every platform
 * @property name the label of the command, without a slash
 * @param aliases further labels of the command
 */
abstract class SurfCommand<S : Audience>(
    val name: String,
    vararg aliases: String,
) {
    /**
     * The further labels of the command.
     */
    val aliases: List<String> = aliases.toList()

    private val definitionResult: Result<CommandDefinition<S>> by lazy {
        runCatching { buildDefinition() }
    }

    /**
     * The command as [define] declared it. The first read builds it; a definition that failed is
     * not built again, and every read throws the same exception.
     */
    @InternalSurfApi
    val definition: CommandDefinition<S>
        get() = definitionResult.getOrThrow()

    /**
     * Declares what can follow the labels of the command.
     *
     * surf-api calls this function once for each command, on any thread.
     */
    protected abstract fun CommandScope<S>.define()

    private fun buildDefinition(): CommandDefinition<S> {
        val root = NodeDraft<S>(parent = null, names = listOf(name) + aliases, argument = null)

        try {
            root.requireDistinctNames()
            CommandScope(root).declare { define() }

            return CommandDefinition(description = root.description, root = root.build())
        } catch (exception: CommandDefinitionException) {
            throw exception
        } catch (exception: Exception) {
            root.fail("its definition failed", cause = exception)
        }
    }
}

/**
 * Returns the command [name], which [block] declares.
 *
 * [block] takes the place of [SurfCommand.define] and runs when that function would.
 */
fun <S : Audience> command(
    name: String,
    vararg aliases: String,
    block: CommandScope<S>.() -> Unit,
): SurfCommand<S> {
    return BlockCommand(name, *aliases, block = block)
}

private class BlockCommand<S : Audience>(
    name: String,
    vararg aliases: String,
    private val block: CommandScope<S>.() -> Unit,
) : SurfCommand<S>(name, *aliases) {
    override fun CommandScope<S>.define() {
        block()
    }
}
