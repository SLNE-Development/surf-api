package dev.slne.surf.api.minestom.command.args

import dev.slne.surf.api.minestom.command.argument.Argument
import dev.slne.surf.api.minestom.command.argument.CustomArgument
import dev.slne.surf.api.minestom.command.argument.CustomArgumentInfo
import dev.slne.surf.api.minestom.coroutine.minestomAsyncScope
import kotlinx.coroutines.*

/**
 * Custom argument whose parser suspends.
 *
 * The value of the argument is a [Deferred] that a suspending executor awaits, for example with
 * `args.get<Deferred<User>>("user").await()`.
 *
 * A surf
 * [CommandSyntaxException][dev.slne.surf.api.minestom.command.exception.CommandSyntaxException] or
 * a `WrapperCommandSyntaxException` thrown by the parser surfaces from `await` and the suspending
 * executors report it as a syntax failure. Any other throwable, a Brigadier
 * `CommandSyntaxException` included, is reported as an unexpected failure.
 *
 * The platform parses the command line for tab completion too, so the parser starts on the first
 * `await`, and a command line that is never executed runs no parser. The coroutine runs with the
 * context of [scope] but under a job of its own: an unstarted coroutine never completes, so as a
 * child of [scope] it would stay registered there. Cancelling [scope] therefore does not cancel a
 * parse.
 *
 * The behaviour of [base] carries over as for [CustomArgument]; a default value of [base] is passed
 * through the parser with an empty [CustomArgumentInfo.input].
 *
 * @param base argument that reads the raw value
 * @param scope scope whose context runs the parser
 * @param parser converts the base value to [T]; last, so that a trailing lambda binds to it
 */
class SuspendCustomArgument<T, B>(
    base: Argument<B>,
    scope: () -> CoroutineScope = { minestomAsyncScope },
    parser: suspend CoroutineScope.(CustomArgumentInfo<B>) -> T,
) : CustomArgument<Deferred<T>, B>(
    base = base,
    parser = { info ->
        val parseScope = CoroutineScope(scope().coroutineContext + Job())

        parseScope.async(start = CoroutineStart.LAZY) { parser(info) }
    },
)
