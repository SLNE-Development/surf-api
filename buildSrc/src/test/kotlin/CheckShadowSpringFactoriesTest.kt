import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

class CheckShadowSpringFactoriesTest {

    @TempDir
    lateinit var directory: File

    @Test
    fun `reports nothing when the jar lists every entry of every bundled copy`() {
        val merged = jarWith("merged.jar", "demo.Analyzer=first.Impl,second.Impl\n")
        val first = jarWith("first.jar", "demo.Analyzer=first.Impl\n")
        val second = jarWith("second.jar", "demo.Analyzer=second.Impl\n")

        assertEquals(emptyList(), missingSpringFactoryEntries(merged, listOf(first, second)))
    }

    @Test
    fun `reports the entries of the bundled copies that the jar lost`() {
        val merged = jarWith("merged.jar", "demo.Analyzer=first.Impl\n")
        val first = jarWith("first.jar", "demo.Analyzer=first.Impl\n")
        val second = jarWith("second.jar", "demo.Analyzer=second.Impl\ndemo.Other=other.Impl\n")

        assertEquals(
            listOf("demo.Analyzer=second.Impl (second.jar)", "demo.Other=other.Impl (second.jar)"),
            missingSpringFactoryEntries(merged, listOf(first, second)).sorted(),
        )
    }

    @Test
    fun `reads continued lines and ignores bundled files without the registry`() {
        val merged = jarWith("merged.jar", "demo.Analyzer=first.Impl,second.Impl\n")
        val continued = jarWith("continued.jar", "demo.Analyzer=first.Impl,\\\n  second.Impl\n")
        val unrelated = jarWith("unrelated.jar", null)

        assertEquals(emptyList(), missingSpringFactoryEntries(merged, listOf(continued, unrelated)))
    }

    @Test
    fun `reads the registry of a bundled directory`() {
        val merged = jarWith("merged.jar", "demo.Analyzer=first.Impl\n")
        val classes = File(directory, "classes")
        File(classes, "META-INF").mkdirs()
        File(classes, "META-INF/spring.factories").writeText("demo.Analyzer=second.Impl\n")

        assertEquals(
            listOf("demo.Analyzer=second.Impl (classes)"),
            missingSpringFactoryEntries(merged, listOf(classes)),
        )
    }

    @Test
    fun `reports every entry when the jar has no registry`() {
        val merged = jarWith("merged.jar", null)
        val first = jarWith("first.jar", "demo.Analyzer=first.Impl\n")

        assertEquals(
            listOf("demo.Analyzer=first.Impl (first.jar)"),
            missingSpringFactoryEntries(merged, listOf(first)),
        )
    }

    private fun jarWith(name: String, factories: String?): File {
        val file = File(directory, name)
        val entry = if (factories == null) "demo.txt" else "META-INF/spring.factories"
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(entry))
            zip.write((factories ?: "").toByteArray())
            zip.closeEntry()
        }

        return file
    }
}
