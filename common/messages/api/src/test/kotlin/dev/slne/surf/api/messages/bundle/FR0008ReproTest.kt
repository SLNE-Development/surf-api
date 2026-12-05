package dev.slne.surf.api.messages.bundle

import net.kyori.adventure.translation.GlobalTranslator
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.*
import kotlin.io.path.*
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * `load()` probes the classpath for `<directory>/<baseName>` plus a locale suffix, so the files the
 * KDoc describes (`messages/example.properties` for `pathToBundle = "messages.example"`) are found,
 * copied to the data folder and registered.
 */
class FR0008ReproTest {

    private val workDir = createTempDirectory("fr0008")

    @AfterTest
    fun deleteWorkDir() {
        workDir.toFile().deleteRecursively()
    }

    @Test
    fun `bundle at the documented example path is found on the classpath`() {
        val dataDir = loadBundleAtDocumentedExamplePath()

        val copiedFiles = dataDir.walk()
            .filter { it.extension == "properties" }
            .toList()

        assertTrue(
            copiedFiles.isNotEmpty(),
            "data folder $dataDir holds no .properties file, so no bundle was found",
        )
    }

    @Test
    fun `bundle at the documented example path is translatable in German`() {
        loadBundleAtDocumentedExamplePath()

        assertTrue(
            GlobalTranslator.translator().canTranslate(KEY, Locale.GERMAN),
            "no translation source resolves '$KEY' for ${Locale.GERMAN} after load()",
        )
    }

    private fun loadBundleAtDocumentedExamplePath(): Path {
        val resourceRoot = workDir / "classpath"
        writeBundleFile(resourceRoot / "messages" / "example.properties", "root")
        writeBundleFile(resourceRoot / "messages" / "example_de.properties", "de")
        val dataDir = (workDir / "data").createDirectories()

        URLClassLoader(arrayOf(resourceRoot.toUri().toURL()), javaClass.classLoader).use { loader ->
            SurfMessageBundle(javaClass, "messages.example", dataDir, loader).load()
        }

        return dataDir
    }

    private fun writeBundleFile(file: Path, value: String) {
        file.parent.createDirectories()
        file.writeText("$KEY=$value\n")
    }

    private companion object {
        const val KEY = "fr0008.repro.key"
    }
}
