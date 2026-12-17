package dev.slne.surf.api.paper.command.executors

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.jorel.commandapi.BukkitExecutable
import dev.jorel.commandapi.exceptions.WrapperCommandSyntaxException
import dev.jorel.commandapi.executors.CommandArguments
import dev.jorel.commandapi.kotlindsl.*
import dev.jorel.commandapi.wrappers.NativeProxyCommandSender
import dev.slne.surf.api.command.exception.WrapperCommandExceptionComponent
import dev.slne.surf.api.messages.Colors
import dev.slne.surf.api.messages.adventure.text
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.shared.api.util.PublishedSurfApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import org.bukkit.command.*
import org.bukkit.entity.Entity
import org.bukkit.entity.Player

typealias CoroutineScopeProvider = () -> CoroutineScope

/**
 * Registers an executor that can be run by any [CommandSender] and executes it inside a coroutine.
 *
 * The executor is launched in the provided [CoroutineScope]. Any thrown exceptions are handled
 * consistently and reported back to the sender if applicable.
 *
 * @param scope Provides the [CoroutineScope] that launches the executor. Defaults to the calling
 * plugin's scope, which runs the executor on the dispatcher of its sender.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.anyExecutorSuspend(
    noinline scope: CoroutineScopeProvider = callingPluginCommandScope(),
    crossinline executor: suspend CoroutineScope.(CommandSender, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return anyExecutor { sender, arguments ->
        scope().launchCommandExecutor(sender) {
            executor(sender, arguments)
        }
    }
}

/**
 * Registers an executor that can be run by any [CommandSender] and executes it inside a coroutine.
 *
 * The executor is launched in the provided [CoroutineScope]. Any thrown exceptions are handled
 * consistently and reported back to the sender if applicable.
 *
 * @param scope The [CoroutineScope] that launches the executor.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.anyExecutorSuspend(
    scope: CoroutineScope,
    crossinline executor: suspend CoroutineScope.(CommandSender, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return anyExecutorSuspend(scope = { scope }, executor = executor)
}

/**
 * Registers an executor that can only be run by a [Player] and executes it inside a coroutine.
 *
 * @param scope Provides the [CoroutineScope] that launches the executor. Defaults to the calling
 * plugin's scope, which runs the executor on the dispatcher of its sender.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.playerExecutorSuspend(
    noinline scope: CoroutineScopeProvider = callingPluginCommandScope(),
    crossinline executor: suspend CoroutineScope.(Player, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return playerExecutor { sender, arguments ->
        scope().launchCommandExecutor(sender) {
            executor(sender, arguments)
        }
    }
}

/**
 * Registers an executor that can only be run by a [Player] and executes it inside a coroutine.
 *
 * @param scope The [CoroutineScope] that launches the executor.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.playerExecutorSuspend(
    scope: CoroutineScope,
    crossinline executor: suspend CoroutineScope.(Player, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return playerExecutorSuspend(scope = { scope }, executor = executor)
}

/**
 * Registers an executor that can only be run by an [Entity] and executes it inside a coroutine.
 *
 * @param scope Provides the [CoroutineScope] that launches the executor. Defaults to the calling
 * plugin's scope, which runs the executor on the dispatcher of its sender.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.entityExecutorSuspend(
    noinline scope: CoroutineScopeProvider = callingPluginCommandScope(),
    crossinline executor: suspend CoroutineScope.(Entity, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return entityExecutor { sender, arguments ->
        scope().launchCommandExecutor(sender) {
            executor(sender, arguments)
        }
    }
}

/**
 * Registers an executor that can only be run by an [Entity] and executes it inside a coroutine.
 *
 * @param scope The [CoroutineScope] that launches the executor.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.entityExecutorSuspend(
    scope: CoroutineScope,
    crossinline executor: suspend CoroutineScope.(Entity, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return entityExecutorSuspend(scope = { scope }, executor = executor)
}

/**
 * Registers an executor that can only be run by the console and executes it inside a coroutine.
 *
 * @param scope Provides the [CoroutineScope] that launches the executor. Defaults to the calling
 * plugin's scope, which runs the executor on the dispatcher of its sender.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.consoleExecutorSuspend(
    noinline scope: CoroutineScopeProvider = callingPluginCommandScope(),
    crossinline executor: suspend CoroutineScope.(ConsoleCommandSender, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return consoleExecutor { sender, arguments ->
        scope().launchCommandExecutor(sender) {
            executor(sender, arguments)
        }
    }
}

/**
 * Registers an executor that can only be run by the console and executes it inside a coroutine.
 *
 * @param scope The [CoroutineScope] that launches the executor.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.consoleExecutorSuspend(
    scope: CoroutineScope,
    crossinline executor: suspend CoroutineScope.(ConsoleCommandSender, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return consoleExecutorSuspend(scope = { scope }, executor = executor)
}

/**
 * Registers an executor that can only be run by a command block and executes it inside a coroutine.
 *
 * @param scope Provides the [CoroutineScope] that launches the executor. Defaults to the calling
 * plugin's scope, which runs the executor on the dispatcher of its sender.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.commandBlockExecutorSuspend(
    noinline scope: CoroutineScopeProvider = callingPluginCommandScope(),
    crossinline executor: suspend CoroutineScope.(BlockCommandSender, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return commandBlockExecutor { sender, arguments ->
        scope().launchCommandExecutor(sender) {
            executor(sender, arguments)
        }
    }
}

/**
 * Registers an executor that can only be run by a command block and executes it inside a coroutine.
 *
 * @param scope The [CoroutineScope] that launches the executor.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.commandBlockExecutorSuspend(
    scope: CoroutineScope,
    crossinline executor: suspend CoroutineScope.(BlockCommandSender, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return commandBlockExecutorSuspend(scope = { scope }, executor = executor)
}

/**
 * Registers an executor that can only be run by a [ProxiedCommandSender] and executes it inside a
 * coroutine.
 *
 * @param scope Provides the [CoroutineScope] that launches the executor. Defaults to the calling
 * plugin's scope, which runs the executor on the dispatcher of its sender.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.proxyExecutorSuspend(
    noinline scope: CoroutineScopeProvider = callingPluginCommandScope(),
    crossinline executor: suspend CoroutineScope.(ProxiedCommandSender, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return proxyExecutor { sender, arguments ->
        scope().launchCommandExecutor(sender) {
            executor(sender, arguments)
        }
    }
}

/**
 * Registers an executor that can only be run by a [ProxiedCommandSender] and executes it inside a
 * coroutine.
 *
 * @param scope The [CoroutineScope] that launches the executor.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.proxyExecutorSuspend(
    scope: CoroutineScope,
    crossinline executor: suspend CoroutineScope.(ProxiedCommandSender, CommandArguments) -> Unit,
): BukkitExecutable<*> {
    return proxyExecutorSuspend(scope = { scope }, executor = executor)
}

/**
 * Registers an executor that can only be run by a [NativeProxyCommandSender] and executes it inside
 * a coroutine.
 *
 * @param scope Provides the [CoroutineScope] that launches the executor. Defaults to the calling
 * plugin's scope, which runs the executor on the dispatcher of its sender.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.nativeExecutorSuspend(
    noinline scope: CoroutineScopeProvider = callingPluginCommandScope(),
    crossinline executor: suspend CoroutineScope.(
        NativeProxyCommandSender,
        CommandArguments,
    ) -> Unit,
): BukkitExecutable<*> {
    return nativeExecutor { sender, arguments ->
        scope().launchCommandExecutor(sender) {
            executor(sender, arguments)
        }
    }
}

/**
 * Registers an executor that can only be run by a [NativeProxyCommandSender] and executes it inside
 * a coroutine.
 *
 * @param scope The [CoroutineScope] that launches the executor.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.nativeExecutorSuspend(
    scope: CoroutineScope,
    crossinline executor: suspend CoroutineScope.(
        NativeProxyCommandSender,
        CommandArguments,
    ) -> Unit,
): BukkitExecutable<*> {
    return nativeExecutorSuspend(scope = { scope }, executor = executor)
}

/**
 * Registers an executor that can only be run by a remote console and executes it inside a
 * coroutine.
 *
 * @param scope Provides the [CoroutineScope] that launches the executor. Defaults to the calling
 * plugin's scope, which runs the executor on the dispatcher of its sender.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.remoteConsoleExecutorSuspend(
    noinline scope: CoroutineScopeProvider = callingPluginCommandScope(),
    crossinline executor: suspend CoroutineScope.(
        RemoteConsoleCommandSender,
        CommandArguments,
    ) -> Unit,
): BukkitExecutable<*> {
    return remoteConsoleExecutor { sender, arguments ->
        scope().launchCommandExecutor(sender) {
            executor(sender, arguments)
        }
    }
}

/**
 * Registers an executor that can only be run by a remote console and executes it inside a
 * coroutine.
 *
 * @param scope The [CoroutineScope] that launches the executor.
 * @param executor The suspending executor logic.
 */
inline fun BukkitExecutable<*>.remoteConsoleExecutorSuspend(
    scope: CoroutineScope,
    crossinline executor: suspend CoroutineScope.(
        RemoteConsoleCommandSender,
        CommandArguments,
    ) -> Unit,
): BukkitExecutable<*> {
    return remoteConsoleExecutorSuspend(scope = { scope }, executor = executor)
}

/**
 * Launches a command executor in this [CoroutineScope] and applies unified exception handling.
 *
 * The executor runs on the dispatcher of [sender] when this scope is the calling plugin's default
 * scope, see [commandExecutorContext].
 *
 * [CancellationException] is rethrown to respect coroutine cancellation semantics.
 * All other exceptions are forwarded to [handleCommandFailure].
 *
 * @param sender The command sender that executed the command.
 * @param block The suspending execution logic.
 */
@PublishedApi
@InternalSurfApi
internal inline fun <S : CommandSender> CoroutineScope.launchCommandExecutor(
    sender: S,
    crossinline block: suspend CoroutineScope.() -> Unit,
) {
    launch(commandExecutorContext(sender)) {
        try {
            block()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t

            handleCommandFailure(sender, t)
        }
    }
}

/**
 * Handles failures that occur during command execution.
 *
 * Syntax-related exceptions are sent directly to the sender.
 * Any other exception is logged and a generic error message is sent.
 *
 * @param sender The command sender.
 * @param t The thrown exception.
 */
@PublishedApi
@PublishedSurfApi
internal fun handleCommandFailure(sender: CommandSender, t: Throwable) {
    when (t) {
        is WrapperCommandExceptionComponent -> sender.sendMessage(t.component)
        is WrapperCommandSyntaxException -> sender.sendSyntaxMessageOrRethrow(t.message, t)
        is CommandSyntaxException -> sender.sendSyntaxMessageOrRethrow(t.message, t)
        else -> {
            ComponentLogger.logger()
                .atError()
                .setCause(t)
                .log("Failed to execute command")
            sender.sendMessage(text("Failed to execute command", Colors.ERROR))
        }
    }
}

/**
 * Sends a syntax error message to the sender or rethrows the exception
 * if no message is available.
 *
 * @param message The error message.
 * @param t The originating exception.
 */
@PublishedApi
@PublishedSurfApi
internal fun CommandSender.sendSyntaxMessageOrRethrow(message: String?, t: Throwable) {
    val msg = message ?: throw t

    sendMessage(text(msg, Colors.ERROR))
}
