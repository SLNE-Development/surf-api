package dev.slne.surf.api.command

import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.internal.*
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience

/**
 * Declares one node of a command and what can follow it.
 *
 * What stands side by side in a block is an alternative. [literal] and [argument] with a block open
 * a child. [argument] without a block continues the line: after it, only further arguments without
 * a block and one executor may follow in the same block.
 *
 * ```kotlin
 * command<Audience>("mail") {
 *     argument("target", word()) { target ->
 *         literal("info") {
 *             executes { showMailbox(target()) }
 *         }
 *
 *         literal("send") {
 *             val message = argument("message", string())
 *             val silent = argument("silent", boolean().default(false))
 *
 *             executes { send(target(), message(), silent()) }
 *         }
 *     }
 * }
 * ```
 *
 * A declaration that would make the command ambiguous or a part of it unreachable throws a
 * [CommandDefinitionException].
 *
 * @param S the sender type of the platform
 */
@CommandDsl
class CommandScope<S : Audience> internal constructor(private val start: NodeDraft<S>) {
    private var end = start
    private var isExecuted = false
    private var isComplete = false

    /**
     * Sets the text that the help of the platform shows for the command.
     *
     * @throws CommandDefinitionException in the block of a literal or an argument
     */
    @Throws(CommandDefinitionException::class)
    fun description(text: String) {
        requireOpen()
        if (!start.isRoot) start.fail("only the command itself has a description")

        start.description = text
    }

    /**
     * Requires [permission] for this node and everything that follows it.
     *
     * A permission that only a given optional argument needs belongs to its type, see
     * [requiresPermission].
     *
     * @throws CommandDefinitionException after an argument without a block, or in the block of an
     *   optional argument, where the command would stay open without the argument
     */
    @Throws(CommandDefinitionException::class)
    fun permission(permission: String) {
        requireNoLine("permission")
        start.addPermission(permission)
    }

    /**
     * Hides this node and everything that follows it from a sender that [predicate] rejects.
     *
     * Any thread may call [predicate], so it has to be thread-safe and quick. A platform may pass
     * it a placeholder sender to build its help.
     *
     * @throws CommandDefinitionException after an argument without a block, or in the block of an
     *   optional argument
     */
    @Throws(CommandDefinitionException::class)
    fun requires(predicate: (S) -> Boolean) {
        requireNoLine("requires")
        start.addRequirement(predicate)
    }

    /**
     * Declares the literal [name], also reachable through its [aliases], as an alternative of this
     * block. [block] declares what follows it.
     *
     * @throws CommandDefinitionException after an argument without a block, in the block of a
     *   greedy or an optional argument, or for a name that is repeated among [name] and [aliases]
     *   or that another alternative of this block has
     */
    @Throws(CommandDefinitionException::class)
    fun literal(name: String, vararg aliases: String, block: CommandScope<S>.() -> Unit) {
        requireNoLine("literal '$name'")
        openChild(listOf(name, *aliases), argument = null, block)
    }

    /**
     * Continues the line with the required argument [name].
     *
     * @return the handle that reads the value in an executor
     * @throws CommandDefinitionException after the executor of this block, or if [name] or [type]
     *   cannot stand here
     */
    @Throws(CommandDefinitionException::class)
    fun <T> argument(name: String, type: CommandArgumentType<S, T>): CommandArgument<T> {
        val argument = CommandArgument<T>(name)
        continueLine(requiredArgument(argument, type))

        return argument
    }

    /**
     * Continues the line with the optional argument [name]. The line may end before it.
     *
     * @return the handle that reads the value in an executor
     * @throws CommandDefinitionException after the executor of this block, or if [name] or [type]
     *   cannot stand here
     */
    @Throws(CommandDefinitionException::class)
    fun <T> argument(name: String, type: OptionalArgumentType<S, T>): CommandArgument<T> {
        val argument = CommandArgument<T>(name)
        continueLine(type.toDefinition(argument))

        return argument
    }

    /**
     * Declares the required argument [name] as an alternative of this block. [block] declares what
     * follows it and receives its handle.
     *
     * @throws CommandDefinitionException after an argument without a block, or if [name] or [type]
     *   cannot stand here
     */
    @Throws(CommandDefinitionException::class)
    fun <T> argument(
        name: String,
        type: CommandArgumentType<S, T>,
        block: CommandScope<S>.(CommandArgument<T>) -> Unit,
    ) {
        val argument = CommandArgument<T>(name)
        openBlock(requiredArgument(argument, type)) { block(argument) }
    }

    /**
     * Declares the optional argument [name] as an alternative of this block. The line may end
     * before it, and then runs the executor of [block].
     *
     * @throws CommandDefinitionException after an argument without a block, or if [name] or [type]
     *   cannot stand here
     */
    @Throws(CommandDefinitionException::class)
    fun <T> argument(
        name: String,
        type: OptionalArgumentType<S, T>,
        block: CommandScope<S>.(CommandArgument<T>) -> Unit,
    ) {
        val argument = CommandArgument<T>(name)
        openBlock(type.toDefinition(argument)) { block(argument) }
    }

    /**
     * Makes the argument optional. Its value is `null` when the line ends before it.
     */
    fun <T> CommandArgumentType<S, T>.optional(): OptionalArgumentType<S, T?> {
        return OptionalArgumentType(type = this, isDefaultSuspending = false, default = { null })
    }

    /**
     * Makes the argument optional. Its value is [value] when the line ends before it.
     */
    fun <T> CommandArgumentType<S, T>.default(value: T): OptionalArgumentType<S, T> {
        return OptionalArgumentType(type = this, isDefaultSuspending = false, default = { value })
    }

    /**
     * Makes the argument optional and computes its value with [default] when the line ends before
     * it.
     *
     * [default] runs when the command runs. It may suspend, [fail] and read earlier arguments, so
     * [executesResult] cannot follow the argument.
     */
    fun <T> CommandArgumentType<S, T>.orElse(
        default: suspend SurfCommandContext<S>.() -> T,
    ): OptionalArgumentType<S, T> {
        return OptionalArgumentType(type = this, isDefaultSuspending = true, default = default)
    }

    /**
     * Ends the line with [executor], which may suspend. The command reports 1.
     *
     * The executor also ends every shorter line that leaves out trailing optional arguments.
     *
     * @throws CommandDefinitionException if one of these lines already has an executor
     */
    @Throws(CommandDefinitionException::class)
    fun executes(executor: suspend SurfCommandContext<S>.() -> Unit) {
        requireOpen()
        bind(SuspendingExecutorDefinition(end.arguments(), executor))
    }

    /**
     * Ends the line with [executor], whose number is the result of the command, as
     * `/execute store result` reads it. A command that has to change threads before [executor] can
     * run reports 1.
     *
     * The executor also ends every shorter line that leaves out trailing optional arguments.
     *
     * @throws CommandDefinitionException if one of these lines already has an executor, or if an
     *   argument of the line suspends
     */
    @Throws(CommandDefinitionException::class)
    fun executesResult(executor: SurfCommandContext<S>.() -> Int) {
        requireOpen()

        val arguments = end.arguments()
        val suspending = arguments.firstOrNull { argument -> argument.isSuspending }
        if (suspending != null) {
            end.fail("executesResult cannot follow the suspending argument ${suspending.handle}")
        }

        bind(ResultExecutorDefinition(arguments, executor))
    }

    /**
     * Declares a plain Brigadier node as an alternative of this block. [factory] is called for
     * every compilation and returns a node whose source type is the one of the platform.
     */
    @InternalSurfApi
    fun rawNode(factory: () -> CommandNode<*>) {
        requireNoLine("a raw node")
        start.addRawNode(factory)
    }

    internal fun declare(block: CommandScope<S>.() -> Unit) {
        block()
        isComplete = true
    }

    private fun requiredArgument(
        argument: CommandArgument<*>,
        type: CommandArgumentType<S, *>,
    ): CommandArgumentDefinition<S> {
        return CommandArgumentDefinition(
            handle = argument,
            type = type,
            isSuspending = type.isSuspending,
            default = null,
        )
    }

    private fun continueLine(argument: CommandArgumentDefinition<S>) {
        requireOpen()
        if (isExecuted) {
            end.fail(
                "argument ${argument.handle} must precede the executor or stand in the block of " +
                        "an argument",
            )
        }

        val names = listOf(argument.handle.name)
        val node = NodeDraft(parent = end, names = names, argument = argument)
        end.addChild(node)
        end = node
    }

    private fun openBlock(
        argument: CommandArgumentDefinition<S>,
        block: CommandScope<S>.() -> Unit,
    ) {
        requireNoLine("argument ${argument.handle} with a block")
        openChild(listOf(argument.handle.name), argument, block)
    }

    private fun openChild(
        names: List<String>,
        argument: CommandArgumentDefinition<S>?,
        block: CommandScope<S>.() -> Unit,
    ) {
        val child = NodeDraft(parent = start, names = names, argument = argument)
        start.addChild(child)
        CommandScope(child).declare(block)
    }

    private fun bind(executor: CommandExecutorDefinition<S>) {
        end.bindExecutor(executor)
        isExecuted = true
    }

    private fun requireNoLine(declaration: String) {
        requireOpen()
        if (end !== start) {
            end.fail("$declaration must precede the argument or stand in its block")
        }
    }

    private fun requireOpen() {
        if (isComplete) start.fail("its definition is already complete")
    }
}

/**
 * An argument type whose argument a command line may leave out.
 *
 * [CommandScope.optional], [CommandScope.default] and [CommandScope.orElse] create one.
 *
 * @param S the sender type the argument needs
 * @param T the type of the value
 */
class OptionalArgumentType<in S : Audience, T> internal constructor(
    private val type: CommandArgumentType<S, *>,
    private val isDefaultSuspending: Boolean,
    private val default: suspend SurfCommandContext<S>.() -> T,
) {
    internal fun <C : S> toDefinition(argument: CommandArgument<T>): CommandArgumentDefinition<C> {
        return CommandArgumentDefinition(
            handle = argument,
            type = type,
            isSuspending = type.isSuspending || isDefaultSuspending,
            default = default,
        )
    }
}
