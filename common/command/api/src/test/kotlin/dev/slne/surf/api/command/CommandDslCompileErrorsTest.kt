package dev.slne.surf.api.command

import org.jetbrains.kotlin.cli.common.arguments.K2JVMCompilerArguments
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSourceLocation
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import org.jetbrains.kotlin.config.Services
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.pathString
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class CommandDslCompileErrorsTest {

    @Test
    fun `each wrong definition fails to compile on its marked line`(@TempDir directory: Path) {
        val source = javaClass.getResource("/WrongDefinitions.kt.txt")!!.readText()
        val marked = markedErrors(source)

        val errors = compileErrors(source, directory)

        assertEquals(20, marked.size)
        assertEquals(marked.keys, errors.keys, errors.toString())
        for ((line, diagnostic) in marked) {
            assertContains(errors.getValue(line), diagnostic, message = "line $line")
        }
    }

    private fun markedErrors(source: String): Map<Int, String> {
        val marker = Regex("// ([A-Z_]+)$")

        return source.lines()
            .withIndex()
            .mapNotNull { (index, line) ->
                marker.find(line)?.let { match -> index + 1 to match.groupValues[1] }
            }
            .toMap()
    }

    /**
     * Compiles [source] against the test class path and returns the errors of each line.
     */
    private fun compileErrors(source: String, directory: Path): Map<Int, String> {
        val file = directory / "WrongDefinitions.kt"
        file.writeText(source)

        val errors = ErrorCollector()
        val arguments = K2JVMCompilerArguments().apply {
            freeArgs = listOf(file.pathString)
            destination = (directory / "classes").pathString
            classpath = System.getProperty("java.class.path")
            noStdlib = true
            noReflect = true
            renderInternalDiagnosticNames = true
        }
        K2JVMCompiler().exec(errors, Services.EMPTY, arguments)

        return errors.byLine
    }

    private class ErrorCollector : MessageCollector {
        val byLine = HashMap<Int, String>()

        override fun report(
            severity: CompilerMessageSeverity,
            message: String,
            location: CompilerMessageSourceLocation?,
        ) {
            if (!severity.isError) return

            byLine.merge(location?.line ?: 0, message) { first, second -> "$first\n$second" }
        }

        override fun clear() {
            byLine.clear()
        }

        override fun hasErrors(): Boolean = byLine.isNotEmpty()
    }
}
