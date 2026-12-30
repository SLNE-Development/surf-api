package dev.slne.surf.api.command.impl

import com.google.common.flogger.LogPerBucketingStrategy
import com.mojang.brigadier.Command
import com.mojang.brigadier.RedirectModifier
import com.mojang.brigadier.arguments.ArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.SuggestionProvider
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import com.mojang.brigadier.tree.ArgumentCommandNode
import com.mojang.brigadier.tree.CommandNode
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.function.Predicate

private val log = logger()

/**
 * Whether this node was compiled from an argument type that is declared to read the rest of the
 * line. A node that was not compiled from a command definition declares nothing.
 */
@InternalSurfApi
val CommandNode<*>.isDeclaredGreedy: Boolean
    get() = this is GuardedArgumentNode<*, *> && isGreedy

/**
 * The requirement of one compiled node. A [check] that throws refuses the sender. Such failures are
 * logged at most once a minute for each [path].
 */
internal class NodeRequirement<Source>(
    private val ownerName: String,
    private val path: String,
    private val check: Predicate<Source>,
) : Predicate<Source> {
    override fun test(source: Source): Boolean {
        return try {
            check.test(source)
        } catch (exception: Exception) {
            log.atWarning()
                .withCause(exception)
                .per(path, LogPerBucketingStrategy.knownBounded())
                .atMostEvery(1, TimeUnit.MINUTES)
                .log("A requirement of '%s' of %s failed; the sender is refused.", path, ownerName)
            false
        }
    }
}

/**
 * A literal that suggests nothing to a sender it refuses. Stock Brigadier asks a node for
 * suggestions without checking its requirement.
 *
 * Its builder creates such a literal again.
 *
 * @param supersede receives the source and the input of every suggestion request, of a refused
 *   sender as well
 */
internal class GuardedLiteralNode<Source>(
    literal: String,
    command: Command<Source>?,
    requirement: Predicate<Source>,
    private val supersede: (Source, String) -> Unit,
    redirect: CommandNode<Source>? = null,
    modifier: RedirectModifier<Source>? = null,
    isForking: Boolean = false,
) : LiteralCommandNode<Source>(literal, command, requirement, redirect, modifier, isForking) {
    override fun listSuggestions(
        context: CommandContext<Source>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> {
        supersede(context.source, builder.input)
        if (!canUse(context.source)) return Suggestions.empty()

        return super.listSuggestions(context, builder)
    }

    override fun createBuilder(): LiteralArgumentBuilder<Source> {
        val copy = GuardedLiteralBuilder(literal, supersede)
        copy.requires(requirement)
        copy.forward(redirect, redirectModifier, isFork)
        if (command != null) {
            copy.executes(command)
        }

        return copy
    }
}

private class GuardedLiteralBuilder<Source>(
    literal: String,
    private val supersede: (Source, String) -> Unit,
) : LiteralArgumentBuilder<Source>(literal) {
    override fun build(): LiteralCommandNode<Source> {
        val node = GuardedLiteralNode(
            literal = literal,
            command = command,
            requirement = requirement,
            supersede = supersede,
            redirect = redirect,
            modifier = redirectModifier,
            isForking = isFork,
        )
        for (child in arguments) {
            node.addChild(child)
        }

        return node
    }
}

/**
 * The argument counterpart of [GuardedLiteralNode].
 *
 * Brigadier's argument builder cannot be subclassed, so a copy made with [createBuilder] keeps the
 * requirement and [suggestions] and loses this guard and [supersede]. [suggestions] of a node with
 * a requirement therefore have to check it themselves.
 *
 * @param isGreedy whether the argument type is declared to read the rest of the line
 * @param suggestions answers the suggestion requests in place of [type], or `null` if [type]
 *   answers them itself
 * @param supersede receives the source and the input of every suggestion request, of a refused
 *   sender as well
 */
internal class GuardedArgumentNode<Source, T>(
    name: String,
    type: ArgumentType<T>,
    val isGreedy: Boolean,
    command: Command<Source>?,
    requirement: Predicate<Source>,
    suggestions: SuggestionProvider<Source>?,
    private val supersede: (Source, String) -> Unit,
) : ArgumentCommandNode<Source, T>(
    name,
    type,
    command,
    requirement,
    null,
    null,
    false,
    suggestions,
) {
    override fun listSuggestions(
        context: CommandContext<Source>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> {
        supersede(context.source, builder.input)
        if (!canUse(context.source)) return Suggestions.empty()

        return super.listSuggestions(context, builder)
    }
}
