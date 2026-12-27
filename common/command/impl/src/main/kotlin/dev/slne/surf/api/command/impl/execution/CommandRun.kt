package dev.slne.surf.api.command.impl.execution

import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.CommandArgument
import dev.slne.surf.api.command.SurfCommandContext
import dev.slne.surf.api.command.impl.CommandPlatform
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.internal.CommandExecutorDefinition
import dev.slne.surf.api.command.internal.ResultExecutorDefinition
import dev.slne.surf.api.command.internal.SuspendingExecutorDefinition
import kotlinx.coroutines.*
import net.kyori.adventure.audience.Audience
import kotlin.coroutines.EmptyCoroutineContext

private const val STARTED_RESULT = 1

/**
 * One run of a command line. It is created and started on the thread on which Brigadier executes
 * the line.
 *
 * The result of an `executesResult` executor, or its failure, goes to Brigadier only if the run
 * ends on that thread while [start] launches it. After that, and for every other executor, a
 * failure goes to the reporter of the platform. Which of the two applies depends on the thread that
 * ends the run and on whether the launch is over, so no other thread can race for the result.
 *
 * A run that is cancelled ends silently, for example because the entity of its source is gone. It
 * resolves no further argument and does not start its executor.
 */
internal class CommandRun<Source, S : Audience>(
    private val platform: CommandPlatform<Source, S>,
    private val failures: FailureReports<Source>,
    private val owner: CommandOwner,
    private val brigadier: CommandContext<Source>,
    private val executor: CommandExecutorDefinition<S>,
) {
    private val source = brigadier.source
    private val callingThread = Thread.currentThread()

    /**
     * Whether the launch is over. Brigadier receives no result or failure of the run after that.
     * Only [callingThread] accesses this property, [resultForCaller] and [failureForCaller].
     */
    private var isLaunched = false
    private var resultForCaller = STARTED_RESULT
    private var failureForCaller: CommandSyntaxException? = null

    private val isCallerWaiting: Boolean
        get() = Thread.currentThread() === callingThread && !isLaunched

    /**
     * Starts the run in the scope of the [owner], on the calling thread if it owns the source, and
     * returns the result for Brigadier.
     *
     * @throws CommandSyntaxException if an `executesResult` executor fails while this launches the
     *   run
     */
    fun start(): Int {
        val dispatcher = platform.dispatcherOf(source, owner.scope)
        val isOwned = platform.isOwned(source)
        val start = if (isOwned) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT

        owner.scope.launch(context = dispatcher ?: EmptyCoroutineContext, start = start) {
            run()
        }
        isLaunched = true

        val failure = failureForCaller
        if (failure != null) throw failure

        return resultForCaller
    }

    private suspend fun run() {
        try {
            val result = execute()
            if (isCallerWaiting) {
                resultForCaller = result
            }
        } catch (failure: CommandSyntaxException) {
            fail(failures.forPlatform(failure))
        } catch (cancellation: CancellationException) {
            currentCoroutineContext().ensureActive()
            fail(failures.unexpected(cancellation, ownerName = owner.name, line = brigadier.input))
        } catch (error: Throwable) {
            fail(failures.unexpected(error, ownerName = owner.name, line = brigadier.input))
        }
    }

    private suspend fun execute(): Int {
        val values = ArgumentValues(executor.arguments)
        val context = RunContext(platform, brigadier, platform.senderOf(source), values)
        values.resolve(context)
        currentCoroutineContext().ensureActive()

        return when (executor) {
            is ResultExecutorDefinition -> executor.block(context)
            is SuspendingExecutorDefinition -> {
                executor.block(context)
                STARTED_RESULT
            }
        }
    }

    private fun fail(failure: CommandSyntaxException) {
        if (executor is ResultExecutorDefinition && isCallerWaiting) {
            failureForCaller = failure
        } else {
            platform.report(source, failure)
        }
    }
}

private class RunContext<Source, S : Audience>(
    private val platform: CommandPlatform<Source, S>,
    override val brigadier: CommandContext<Source>,
    override val sender: S,
    private val values: ArgumentValues<S>,
) : SurfCommandContext<S> {
    override val input: String get() = brigadier.input

    override fun hasPermission(permission: String): Boolean {
        return platform.hasPermission(sender, permission)
    }

    override fun <T> CommandArgument<T>.invoke(): T = values[this]
}
