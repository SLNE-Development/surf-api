package dev.slne.surf.api.minestom.command.dsl

import dev.slne.surf.api.minestom.command.executor.*
import dev.slne.surf.api.minestom.coroutine.minestomAsyncScope
import kotlinx.coroutines.CoroutineScope
import net.minestom.server.command.CommandSender
import net.minestom.server.command.ConsoleSender
import net.minestom.server.entity.Player

fun <SELF : CommandExecutable<SELF>> SELF.anyExecutor(
    executor: (CommandSender, CommandArguments) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Normal(ExecutorType.ANY) { info -> executor(info.sender, info.args) },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.playerExecutor(
    executor: (Player, CommandArguments) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Normal(ExecutorType.PLAYER) { info ->
            val player = info.sender
            check(player is Player) { "PLAYER executor received ${player::class.qualifiedName}" }

            executor(player, info.args)
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.consoleExecutor(
    executor: (ConsoleSender, CommandArguments) -> Unit,
): SELF {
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

fun <SELF : CommandExecutable<SELF>> SELF.anyExecutionInfo(
    executor: (ExecutionInfo<CommandSender>) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Normal(ExecutorType.ANY) { info -> executor(info) },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.playerExecutionInfo(
    executor: (ExecutionInfo<Player>) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Normal(ExecutorType.PLAYER) { info ->
            val player = info.sender
            check(player is Player) { "PLAYER executor received ${player::class.qualifiedName}" }

            executor(ExecutionInfo(player, info.args, info.input))
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.consoleExecutionInfo(
    executor: (ExecutionInfo<ConsoleSender>) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Normal(ExecutorType.CONSOLE) { info ->
            val console = info.sender
            check(console is ConsoleSender) {
                "CONSOLE executor received ${console::class.qualifiedName}"
            }
            executor(ExecutionInfo(console, info.args, info.input))
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.anyResultingExecutor(
    executor: (CommandSender, CommandArguments) -> Int,
): SELF {
    return addExecutor(
        ExecutorDefinition.Resulting(ExecutorType.ANY) { info -> executor(info.sender, info.args) },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.playerResultingExecutor(
    executor: (Player, CommandArguments) -> Int,
): SELF {
    return addExecutor(
        ExecutorDefinition.Resulting(ExecutorType.PLAYER) { info ->
            val player = info.sender
            check(player is Player) { "PLAYER executor received ${player::class.qualifiedName}" }

            executor(player, info.args)
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.consoleResultingExecutor(
    executor: (ConsoleSender, CommandArguments) -> Int,
): SELF {
    return addExecutor(
        ExecutorDefinition.Resulting(ExecutorType.CONSOLE) { info ->
            val console = info.sender
            check(console is ConsoleSender) {
                "CONSOLE executor received ${console::class.qualifiedName}"
            }
            executor(console, info.args)
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.anyResultingExecutionInfo(
    executor: (ExecutionInfo<CommandSender>) -> Int,
): SELF {
    return addExecutor(
        ExecutorDefinition.Resulting(ExecutorType.ANY) { info -> executor(info) },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.playerResultingExecutionInfo(
    executor: (ExecutionInfo<Player>) -> Int,
): SELF {
    return addExecutor(
        ExecutorDefinition.Resulting(ExecutorType.PLAYER) { info ->
            val player = info.sender
            check(player is Player) { "PLAYER executor received ${player::class.qualifiedName}" }

            executor(ExecutionInfo(player, info.args, info.input))
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.consoleResultingExecutionInfo(
    executor: (ExecutionInfo<ConsoleSender>) -> Int,
): SELF {
    return addExecutor(
        ExecutorDefinition.Resulting(ExecutorType.CONSOLE) { info ->
            val console = info.sender
            check(console is ConsoleSender) {
                "CONSOLE executor received ${console::class.qualifiedName}"
            }
            executor(ExecutionInfo(console, info.args, info.input))
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.anyExecutorSuspend(
    scope: () -> CoroutineScope = { minestomAsyncScope },
    executor: suspend CoroutineScope.(CommandSender, CommandArguments) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Suspending(ExecutorType.ANY, scope) { info ->
            executor(info.sender, info.args)
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.anyExecutorSuspend(
    scope: CoroutineScope,
    executor: suspend CoroutineScope.(CommandSender, CommandArguments) -> Unit,
): SELF = anyExecutorSuspend(scope = { scope }, executor = executor)

fun <SELF : CommandExecutable<SELF>> SELF.playerExecutorSuspend(
    scope: () -> CoroutineScope = { minestomAsyncScope },
    executor: suspend CoroutineScope.(Player, CommandArguments) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Suspending(ExecutorType.PLAYER, scope) { info ->
            val player = info.sender
            check(player is Player) { "PLAYER executor received ${player::class.qualifiedName}" }

            executor(player, info.args)
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.playerExecutorSuspend(
    scope: CoroutineScope,
    executor: suspend CoroutineScope.(Player, CommandArguments) -> Unit,
): SELF = playerExecutorSuspend(scope = { scope }, executor = executor)

fun <SELF : CommandExecutable<SELF>> SELF.consoleExecutorSuspend(
    scope: () -> CoroutineScope = { minestomAsyncScope },
    executor: suspend CoroutineScope.(ConsoleSender, CommandArguments) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Suspending(ExecutorType.CONSOLE, scope) { info ->
            val console = info.sender
            check(console is ConsoleSender) {
                "CONSOLE executor received ${console::class.qualifiedName}"
            }
            executor(console, info.args)
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.consoleExecutorSuspend(
    scope: CoroutineScope,
    executor: suspend CoroutineScope.(ConsoleSender, CommandArguments) -> Unit,
): SELF = consoleExecutorSuspend(scope = { scope }, executor = executor)

fun <SELF : CommandExecutable<SELF>> SELF.anyExecutionInfoExecutorSuspend(
    scope: () -> CoroutineScope = { minestomAsyncScope },
    executor: suspend CoroutineScope.(ExecutionInfo<CommandSender>) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Suspending(ExecutorType.ANY, scope) { info -> executor(info) },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.anyExecutionInfoExecutorSuspend(
    scope: CoroutineScope,
    executor: suspend CoroutineScope.(ExecutionInfo<CommandSender>) -> Unit,
): SELF = anyExecutionInfoExecutorSuspend(scope = { scope }, executor = executor)

fun <SELF : CommandExecutable<SELF>> SELF.playerExecutionInfoExecutorSuspend(
    scope: () -> CoroutineScope = { minestomAsyncScope },
    executor: suspend CoroutineScope.(ExecutionInfo<Player>) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Suspending(ExecutorType.PLAYER, scope) { info ->
            val player = info.sender
            check(player is Player) { "PLAYER executor received ${player::class.qualifiedName}" }

            executor(ExecutionInfo(player, info.args, info.input))
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.playerExecutionInfoExecutorSuspend(
    scope: CoroutineScope,
    executor: suspend CoroutineScope.(ExecutionInfo<Player>) -> Unit,
): SELF = playerExecutionInfoExecutorSuspend(scope = { scope }, executor = executor)

fun <SELF : CommandExecutable<SELF>> SELF.consoleExecutionInfoExecutorSuspend(
    scope: () -> CoroutineScope = { minestomAsyncScope },
    executor: suspend CoroutineScope.(ExecutionInfo<ConsoleSender>) -> Unit,
): SELF {
    return addExecutor(
        ExecutorDefinition.Suspending(ExecutorType.CONSOLE, scope) { info ->
            val console = info.sender
            check(console is ConsoleSender) {
                "CONSOLE executor received ${console::class.qualifiedName}"
            }
            executor(ExecutionInfo(console, info.args, info.input))
        },
    )
}

fun <SELF : CommandExecutable<SELF>> SELF.consoleExecutionInfoExecutorSuspend(
    scope: CoroutineScope,
    executor: suspend CoroutineScope.(ExecutionInfo<ConsoleSender>) -> Unit,
): SELF = consoleExecutionInfoExecutorSuspend(scope = { scope }, executor = executor)
