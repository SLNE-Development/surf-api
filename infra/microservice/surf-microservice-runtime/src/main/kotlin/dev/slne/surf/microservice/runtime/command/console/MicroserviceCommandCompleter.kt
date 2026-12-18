package dev.slne.surf.microservice.runtime.command.console

import dev.slne.surf.microservice.runtime.command.MicroserviceCommandDispatcher
import org.jline.reader.Candidate
import org.jline.reader.Completer
import org.jline.reader.LineReader
import org.jline.reader.ParsedLine

/**
 * Completes the first word of a console line with the labels of the commands that [dispatcher]
 * lists, ignoring case. Later words get no candidates.
 */
internal class MicroserviceCommandCompleter(
    private val dispatcher: MicroserviceCommandDispatcher,
) : Completer {
    override fun complete(
        reader: LineReader?,
        line: ParsedLine,
        candidates: MutableList<Candidate>,
    ) {
        if (line.wordIndex() != 0) return

        for (label in dispatcher.labels()) {
            if (label.startsWith(line.word(), ignoreCase = true)) {
                candidates += Candidate(label)
            }
        }
    }
}
