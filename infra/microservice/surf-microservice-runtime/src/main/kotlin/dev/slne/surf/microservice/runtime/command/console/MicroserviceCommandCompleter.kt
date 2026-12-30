package dev.slne.surf.microservice.runtime.command.console

import com.mojang.brigadier.suggestion.Suggestion
import com.mojang.brigadier.suggestion.Suggestions
import dev.slne.surf.microservice.api.command.MicroserviceCommandSender
import dev.slne.surf.microservice.runtime.command.CommandText
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandRegistrar
import net.kyori.adventure.text.ComponentLike
import org.jline.reader.Candidate
import org.jline.reader.Completer
import org.jline.reader.LineReader
import org.jline.reader.ParsedLine
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration.Companion.seconds

private val TIMEOUT = 5.seconds

/**
 * Completes a console line with the suggestions of its command, as [sender] asks for them.
 *
 * A candidate replaces the word at the cursor, so a suggestion that would change what stands before
 * that word is left out. Providers that take longer than [TIMEOUT] are cancelled.
 */
internal class MicroserviceCommandCompleter(
    private val commands: MicroserviceCommandRegistrar,
    private val sender: MicroserviceCommandSender,
) : Completer {
    override fun complete(
        reader: LineReader?,
        line: ParsedLine,
        candidates: MutableList<Candidate>,
    ) {
        val typed = line.line().substring(0, line.cursor())
        val wordStart = typed.length - line.wordCursor()

        for (suggestion in suggestionsFor(typed).list) {
            val completed = suggestion.apply(typed)
            if (!completed.regionMatches(0, typed, 0, wordStart, ignoreCase = true)) continue

            candidates += Candidate(
                completed.substring(wordStart),
                suggestion.text,
                null,
                descriptionOf(suggestion),
                null,
                null,
                true,
            )
        }
    }

    private fun suggestionsFor(typed: String): Suggestions {
        val request = commands.suggest(sender, typed)

        return try {
            request.get(TIMEOUT.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            commands.cancelSuggestions(sender)
            Suggestions.empty().join()
        }
    }

    private fun descriptionOf(suggestion: Suggestion): String? {
        val tooltip = suggestion.tooltip
        if (tooltip !is ComponentLike) return tooltip?.string

        return CommandText.render(tooltip.asComponent(), colors = null)
    }
}
