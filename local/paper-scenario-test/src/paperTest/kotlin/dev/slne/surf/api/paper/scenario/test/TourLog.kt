package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.server.harness.PaperServer
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.TestWatcher
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import kotlin.io.path.createDirectories
import kotlin.io.path.name

/**
 * Reads the console log of a tour for what must never appear in it.
 *
 * A finding is an `ERROR` or `FATAL` line, a stack frame, an unhandled coroutine exception, a
 * failed context and the messages the server and surf-api print for a thread-ownership
 * violation. Lines of [KNOWN_SERVER_NOISE] are not findings: the server logs them on every clean
 * boot, and the report lists them as notes instead of dropping them silently.
 *
 * Each [step] claims the lines it logged, so that [unclaimedFindings] reads only what no step saw.
 */
class TourLog(private val server: PaperServer) {

    private val claimed = mutableListOf<IntRange>()

    /**
     * Runs [block] and fails when it fails or when the server logged a finding while it ran.
     *
     * The failure carries the findings, which hold the stack frames of whatever threw.
     */
    fun step(block: () -> Unit) {
        val from = server.mark()
        var failure: Throwable? = null

        try {
            block()
        } catch (thrown: Throwable) {
            failure = thrown
        }

        Thread.sleep(LOG_SETTLE_MILLIS)

        val to = server.mark()
        claimed += from until to
        val found = findings(server.lines().subList(from, to))

        if (failure == null && found.isEmpty()) return

        val message = buildString {
            if (failure != null) {
                append("The step failed: ${failure.message}")
            } else {
                append("The step passed but the console logged findings.")
            }

            if (found.isNotEmpty()) {
                append("\n\nFindings in the console log while the step ran:\n")
                append(found.joinToString("\n") { "  | $it" })
            }
        }

        throw AssertionError(message, failure)
    }

    /**
     * The findings in every line of the current run that no [step] claimed.
     */
    fun unclaimedFindings(): List<String> {
        val lines = server.lines()
        val unclaimed = lines.filterIndexed { index, _ -> claimed.none { index in it } }

        return findings(unclaimed)
    }

    /**
     * The lines of the current run that [KNOWN_SERVER_NOISE] explains.
     */
    fun notes(): List<String> {
        return server.lines().filter { line -> KNOWN_SERVER_NOISE.any { it in line } }
    }

    /**
     * Copies the console log of every run to the tour report folder under [name].
     */
    fun saveConsole(name: String) {
        val folder = reportFolder(server.directory.path)

        Files.copy(
            server.consoleLog,
            folder.resolve("$name-console.log"),
            StandardCopyOption.REPLACE_EXISTING,
        )
    }

    companion object {

        private const val LOG_SETTLE_MILLIS = 500L

        /**
         * What is no finding although it matches: the server logs the first line on every clean
         * boot before any plugin is loaded, and logs the second, with its stack, for the
         * deliberate check of `DispatchersProbe` that asks the tick-thread guard to accept an
         * asynchronous thread. The third, also with its stack, is the requirement of
         * `DslProbeCommand` that throws on purpose while Paper builds its help.
         */
        val KNOWN_SERVER_NOISE = listOf(
            "No key layers in MapLike",
            "Thread failed main thread check: the tour's async check",
            "A requirement of '/dslprobe staff' of SurfScenarioProbe failed",
        )

        private val LEVEL = Regex("""^\[\d\d:\d\d:\d\d (ERROR|FATAL)]""")

        private val STACK_FRAME = Regex("""^\s+at [\w.$/-]+\(""")

        private val THROWABLE_LINE = Regex("""^[\w.$]+(Exception|Error|Throwable)(: .*)?$""")

        private val MARKERS = listOf(
            "Unhandled exception",
            "Exception in thread",
            "failed main thread check",
            "wrong thread",
            "non-owned",
            "not owned",
            "ThreadCheck",
            "PluginContextException",
            "ContextFailureAnalyzedException",
            "Failed to run bootstrapper",
            "Error occurred while",
            "Could not pass event",
            "still held",
            "Caused by:",
        )

        /**
         * Where the tours write their reports: beside the server directory, below the build
         * directory.
         */
        fun reportFolder(serverDirectory: Path): Path {
            return serverDirectory.resolveSibling("tour-report").createDirectories()
        }

        /**
         * The lines that are findings, without those a known server noise line explains.
         */
        fun findings(lines: List<String>): List<String> {
            val found = mutableListOf<String>()
            var isInNoise = false

            for (line in lines) {
                val isNoise = KNOWN_SERVER_NOISE.any { it in line }

                isInNoise = isNoise || (isInNoise && isContinuation(line))

                if (!isInNoise && isFinding(line)) {
                    found += line
                }
            }

            return found
        }

        private fun isContinuation(line: String): Boolean {
            return STACK_FRAME.containsMatchIn(line) ||
                THROWABLE_LINE.matches(line) ||
                line.startsWith("Caused by:") ||
                line.trimStart().startsWith("... ")
        }

        private fun isFinding(line: String): Boolean {
            return LEVEL.containsMatchIn(line) ||
                STACK_FRAME.containsMatchIn(line) ||
                MARKERS.any { it in line }
        }
    }
}

/**
 * Appends one row per finished test to `<class>-<jar>.tsv` in the tour report folder: the test's
 * name, `PASS` or `FAIL`, and the failure message on one line.
 */
class TourReport : TestWatcher {

    override fun testSuccessful(context: ExtensionContext) {
        append(context, "PASS", "")
    }

    override fun testFailed(context: ExtensionContext, cause: Throwable?) {
        append(context, "FAIL", cause?.message.orEmpty())
    }

    private fun append(context: ExtensionContext, status: String, detail: String) {
        val file = current?.resolve("${context.requiredTestClass.simpleName}.tsv") ?: return
        val row = listOf(
            context.displayName,
            status,
            detail.replace("\r", "").replace("\n", "\\n").replace("\t", " "),
        ).joinToString("\t", postfix = "\n")

        Files.writeString(file, row, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
    }

    companion object {

        @Volatile
        private var current: Path? = null

        /**
         * Starts a report for the class of [testClass] that runs on [jarName]: rows go to
         * `<class>.tsv` below `tour-report/<jar>`.
         */
        fun begin(serverDirectory: Path, testClass: String, jarName: String) {
            val folder = TourLog.reportFolder(serverDirectory).resolve(jarName).createDirectories()
            Files.deleteIfExists(folder.resolve("$testClass.tsv"))

            current = folder
            println("Tour $testClass runs the server jar $jarName (${serverDirectory.name})")
        }
    }
}

/**
 * Fails with [message] when [findings] is not empty.
 */
internal fun failOnFindings(message: String, findings: List<String>) {
    if (findings.isEmpty()) return

    fail<Unit>("$message\n" + findings.joinToString("\n") { "  | $it" })
}
