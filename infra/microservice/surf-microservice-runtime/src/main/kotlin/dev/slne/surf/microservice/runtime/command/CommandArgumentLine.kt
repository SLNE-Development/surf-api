package dev.slne.surf.microservice.runtime.command

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.ParseResults
import com.mojang.brigadier.StringReader
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.tree.ArgumentCommandNode
import com.mojang.brigadier.tree.CommandNode
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.slne.surf.api.command.impl.isDeclaredGreedy

/**
 * Returns the line that runs [command] with [arguments], in which Brigadier reads each argument as
 * it is given.
 *
 * Each path of [command] gives a candidate, and the first that Brigadier reads along that path
 * wins, with one node for each argument. As in Brigadier, a literal wins over a sibling argument:
 * an argument that names a literal follows that literal only. A greedy argument, which is a greedy
 * string or a type declared as greedy, takes the remaining arguments as they are, joined by spaces.
 * A string is quoted where Brigadier would split or unquote it: if it holds whitespace, is empty or
 * starts with a quote, or if a quotable string reads it and it is no unquoted word.
 *
 * Any other type gets the argument as it is, because quotes may reach it as part of the value. It
 * cannot take an argument that is one quoted text, whose quotes it may remove, and neither can a
 * type declared as greedy that is no greedy string. A type that reads a space only in quotes cannot
 * take an argument with one.
 *
 * Without such a candidate, the returned line is one that Brigadier refuses with its own message.
 *
 * @return the line, or `null` if the only line there is would run with the arguments read
 *   differently
 */
internal fun <S> commandLineOf(
    dispatcher: CommandDispatcher<S>,
    command: CommandNode<S>,
    arguments: List<String>,
    source: S,
): String? {
    val label = Word(command, command.name)

    for (rest in candidates(command, arguments, index = 0)) {
        val words = listOf(label) + rest
        val line = words.joinToString(" ") { it.text }
        if (dispatcher.parse(line, source).reads(words)) return line
    }

    val quoted = arguments.map { argument -> quoteIfSplit(argument, isQuotable = false) }
    val line = (listOf(command.name) + quoted).joinToString(" ")

    return line.takeUnless { dispatcher.parse(line, source).isRunnable() }
}

/**
 * The [text] of one argument in a line, written for [node].
 */
private class Word<S>(val node: CommandNode<S>, val text: String)

/**
 * Returns how the [arguments] from [index] on can be written along each path below [node].
 */
private fun <S> candidates(
    node: CommandNode<S>,
    arguments: List<String>,
    index: Int,
): Sequence<List<Word<S>>> {
    if (index == arguments.size) return sequenceOf(emptyList())

    val argument = arguments[index]

    return node.childrenTriedFor(argument).flatMap { child ->
        if (child is ArgumentCommandNode<S, *> && child.takesRest()) {
            val remaining = arguments.drop(index).joinToString(" ")
            if (!child.isGreedyString() && isQuotedText(remaining)) {
                return@flatMap emptySequence()
            }

            sequenceOf(listOf(Word(child, remaining)))
        } else {
            val text = if (child is ArgumentCommandNode<S, *>) {
                child.spellingOf(argument)
            } else {
                argument
            }
            if (text == null) return@flatMap emptySequence()

            val word = Word(child, text)

            candidates(child, arguments, index + 1).map { rest -> listOf(word) + rest }
        }
    }
}

/**
 * Returns the children that Brigadier tries for the word [argument]: the literal of that name, or
 * else the arguments.
 */
private fun <S> CommandNode<S>.childrenTriedFor(argument: String): Sequence<CommandNode<S>> {
    val children = (redirect ?: this).children
    val literal = children.find { child -> child is LiteralCommandNode && child.name == argument }
    if (literal != null) return sequenceOf(literal)

    return children.asSequence().filter { child -> child is ArgumentCommandNode<*, *> }
}

/**
 * Returns whether Brigadier reads the whole line as [words], each with its node.
 */
private fun <S> ParseResults<S>.reads(words: List<Word<S>>): Boolean {
    val parsed = generateSequence(context) { it.child }
        .flatMap { it.nodes }
        .toList()

    return !reader.canRead() &&
            parsed.size == words.size &&
            parsed.zip(words).all { (read, word) ->
                read.node === word.node && read.range.length == word.text.length
            }
}

private fun <S> ParseResults<S>.isRunnable(): Boolean {
    return !reader.canRead() && generateSequence(context) { it.child }.last().command != null
}

private fun ArgumentCommandNode<*, *>.takesRest(): Boolean {
    return isDeclaredGreedy || isGreedyString()
}

private fun ArgumentCommandNode<*, *>.isGreedyString(): Boolean {
    val type = type

    return type is StringArgumentType && type.type == StringArgumentType.StringType.GREEDY_PHRASE
}

/**
 * Returns how [argument] is written for this node, which does not take the rest of the line, or
 * `null` for a quoted text that its type might unquote.
 */
private fun ArgumentCommandNode<*, *>.spellingOf(argument: String): String? {
    val type = type
    if (type !is StringArgumentType) return argument.takeUnless(::isQuotedText)

    val isQuotable = type.type == StringArgumentType.StringType.QUOTABLE_PHRASE

    return quoteIfSplit(argument, isQuotable)
}

/**
 * Returns whether the whole [argument] is one quoted text, whose quotes a type may remove.
 */
private fun isQuotedText(argument: String): Boolean {
    if (argument.isEmpty() || !StringReader.isQuotedStringStart(argument.first())) return false

    val reader = StringReader(argument)

    return try {
        reader.readQuotedString()
        !reader.canRead()
    } catch (_: CommandSyntaxException) {
        false
    }
}

private fun quoteIfSplit(argument: String, isQuotable: Boolean): String {
    if (argument.isEmpty()) return "\"\""

    val isQuoted = isQuotable ||
            argument.any(Char::isWhitespace) ||
            StringReader.isQuotedStringStart(argument.first())
    if (!isQuoted) return argument

    return StringArgumentType.escapeIfRequired(argument)
}
