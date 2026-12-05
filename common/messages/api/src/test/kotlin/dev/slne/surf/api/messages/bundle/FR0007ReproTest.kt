package dev.slne.surf.api.messages.bundle

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.translation.GlobalTranslator
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.*
import kotlin.io.path.*
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A bundle laid out as documented (`messages/<Name>.properties` with `messages/<Name>_de.properties`,
 * loaded with `pathToBundle = "messages.<Name>"`) registers its German translation, renders the
 * translated text instead of the raw key and copies the bundled files to the data folder.
 */
class FR0007ReproTest {

    private val workDir = createTempDirectory("fr0007")

    @AfterTest
    fun deleteWorkDir() {
        workDir.toFile().deleteRecursively()
    }

    @Test
    fun `documented bundle layout registers a German translation`() {
        loadDocumentedBundle()

        assertTrue(
            GlobalTranslator.translator().canTranslate(KEY, Locale.GERMAN),
            "no translation source resolves '$KEY' for ${Locale.GERMAN} after load()",
        )
    }

    @Test
    fun `documented bundle layout renders the translated text instead of the raw key`() {
        loadDocumentedBundle()

        val rendered = GlobalTranslator.render(Component.translatable(KEY), Locale.GERMAN)

        assertEquals(
            "de",
            (rendered as? TextComponent)?.content(),
            "rendered component is still $rendered",
        )
    }

    @Test
    fun `documented bundle layout copies the bundled files to the data folder`() {
        val dataDir = loadDocumentedBundle()

        val copiedFiles = dataDir.walk()
            .filter { it.extension == "properties" }
            .toList()

        assertTrue(copiedFiles.isNotEmpty(), "data folder $dataDir holds no .properties file")
    }

    private fun loadDocumentedBundle(): Path {
        val resourceRoot = workDir / "classpath"
        writeBundleFile(resourceRoot / "messages" / "ReproSeven.properties", "root")
        writeBundleFile(resourceRoot / "messages" / "ReproSeven_de.properties", "de")
        val dataDir = (workDir / "data").createDirectories()

        URLClassLoader(arrayOf(resourceRoot.toUri().toURL()), javaClass.classLoader).use { loader ->
            SurfMessageBundle(javaClass, "messages.ReproSeven", dataDir, loader).load()
        }

        return dataDir
    }

    private fun writeBundleFile(file: Path, value: String) {
        file.parent.createDirectories()
        file.writeText("$KEY=$value\n")
    }

    private companion object {
        const val KEY = "fr0007.repro.key"
    }
}
