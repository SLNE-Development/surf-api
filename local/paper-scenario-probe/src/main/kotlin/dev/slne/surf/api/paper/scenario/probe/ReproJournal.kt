package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.spring.SpringComponent
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Appends lines to a file in the server's working directory, for reproductions that must observe
 * code which runs after the probe's context closed, where a request reply is no longer possible.
 */
@SpringComponent
class ReproJournal {

    fun write(line: String) {
        Files.writeString(
            Path.of(FILE),
            line + System.lineSeparator(),
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    }

    companion object {
        const val FILE = "repro-journal.txt"
    }
}
