package dev.slne.surf.api.minestom.command.executor

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import kotlinx.coroutines.CoroutineScope
import net.minestom.server.command.CommandSender
import net.minestom.server.command.ConsoleSender
import net.minestom.server.entity.Player
import org.jetbrains.annotations.ApiStatus

enum class ExecutorType {
    ANY,
    PLAYER,
    CONSOLE,
}

/**
 * Sender, parsed arguments and raw command line of one command execution.
 *
 * Only the platform creates instances.
 *
 * @property input raw command line the dispatch started from
 */
class ExecutionInfo<S : CommandSender> @InternalSurfApi constructor(
    val sender: S,
    val args: CommandArguments,
    val input: String,
)

/**
 * An executor registered on a command, a tree or an argument, with the sender type it serves.
 *
 * Only the platform creates instances; the constructors are internal API.
 */
sealed interface ExecutorDefinition {
    val type: ExecutorType

    class Normal @InternalSurfApi constructor(
        override val type: ExecutorType,
        val executor: (ExecutionInfo<CommandSender>) -> Unit,
    ) : ExecutorDefinition

    class Resulting @InternalSurfApi constructor(
        override val type: ExecutorType,
        val executor: (ExecutionInfo<CommandSender>) -> Int,
    ) : ExecutorDefinition

    class Suspending @InternalSurfApi constructor(
        override val type: ExecutorType,
        val scopeProvider: () -> CoroutineScope,
        val executor: suspend CoroutineScope.(ExecutionInfo<CommandSender>) -> Unit,
    ) : ExecutorDefinition
}

@ApiStatus.NonExtendable
interface CommandExecutable<SELF : CommandExecutable<SELF>> {
    @InternalSurfApi
    fun addExecutor(definition: ExecutorDefinition): SELF

    fun executes(executor: (CommandSender, CommandArguments) -> Unit): SELF {
        return addExecutor(
            ExecutorDefinition.Normal(ExecutorType.ANY) { info ->
                executor(
                    info.sender,
                    info.args,
                )
            },
        )
    }

    fun executesPlayer(executor: (Player, CommandArguments) -> Unit): SELF {
        return addExecutor(
            ExecutorDefinition.Normal(ExecutorType.PLAYER) { info ->
                val player = info.sender
                check(player is Player) {
                    "PLAYER executor received ${player::class.qualifiedName}"
                }
                executor(player, info.args)
            },
        )
    }

    fun executesConsole(executor: (ConsoleSender, CommandArguments) -> Unit): SELF {
        return addExecutor(
            ExecutorDefinition.Normal(ExecutorType.CONSOLE) { info ->
                val console = info.sender
                check(console is ConsoleSender) {
                    "CONSOLE executor received ${console::class.qualifiedName}"
                }
                executor(console, info.args)
            },
        )
    }
}
