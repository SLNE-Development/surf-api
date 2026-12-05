package dev.slne.surf.api.messages.bundle

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.translation.GlobalTranslator
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.*
import kotlin.io.path.*
import kotlin.test.*

/**
 * Every test uses its own bundle name and message key, so no test depends on the translation
 * sources another test registered with [GlobalTranslator].
 */
class SurfMessageBundleTest {

    private val workDir = createTempDirectory("surf-message-bundle")
    private val resourceRoot = (workDir / "classpath").createDirectories()
    private val dataDir = (workDir / "data").createDirectories()

    @AfterTest
    fun deleteWorkDir() {
        workDir.toFile().deleteRecursively()
    }

    @Test
    fun `files register under the locale of their file name`() {
        val key = "surf.bundle.test.locales"
        writeFile(resourceRoot / "messages" / "Locales.properties", "$key=root")
        writeFile(resourceRoot / "messages" / "Locales_de.properties", "$key=de")
        writeFile(resourceRoot / "messages" / "Locales_de_DE.properties", "$key=de-DE")

        load("messages.Locales")

        assertEquals("de", render(key, Locale.GERMAN))
        assertEquals("de-DE", render(key, Locale.GERMANY))
        assertEquals("root", render(key, Locale.FRENCH))
    }

    @Test
    fun `bundle without a directory is found at the classpath root`() {
        val key = "surf.bundle.test.flat"
        writeFile(resourceRoot / "Flat.properties", "$key=root")
        writeFile(resourceRoot / "Flat_de.properties", "$key=de")

        load("Flat")

        assertEquals("de", render(key, Locale.GERMAN))
        assertTrue((dataDir / "Flat_de.properties").isRegularFile())
    }

    @Test
    fun `existing data folder file keeps its values and receives missing keys`() {
        val key = "surf.bundle.test.merge"
        writeFile(resourceRoot / "messages" / "Merge.properties", "$key=bundled\nmissing=added")
        writeFile(dataDir / "messages" / "Merge.properties", "$key=edited")

        load("messages.Merge")

        val properties = Properties()
        (dataDir / "messages" / "Merge.properties").inputStream().use { properties.load(it) }
        assertEquals("edited", properties.getProperty(key))
        assertEquals("added", properties.getProperty("missing"))
        assertEquals("edited", render(key, Locale.ENGLISH))
    }

    @Test
    fun `non-ASCII values stay readable in the copied file and render unchanged`() {
        val key = "surf.bundle.test.umlauts"
        writeFile(resourceRoot / "messages" / "Umlauts.properties", "$key=Grüße ä")

        load("messages.Umlauts")

        val copied = (dataDir / "messages" / "Umlauts.properties").readText()
        assertTrue(copied.contains("Grüße ä"), "copied file does not hold the UTF-8 value: $copied")
        assertEquals("Grüße ä", render(key, Locale.ENGLISH))
    }

    @Test
    fun `locale file that exists only in the data folder is registered`() {
        val key = "surf.bundle.test.operator"
        writeFile(resourceRoot / "messages" / "Operator.properties", "$key=root")
        writeFile(dataDir / "messages" / "Operator_fr.properties", "$key=fr")

        load("messages.Operator")

        assertEquals("fr", render(key, Locale.FRENCH))
        assertEquals("root", render(key, Locale.GERMAN))
    }

    @Test
    fun `file of another bundle with a similar name is not read as a locale`() {
        val key = "surf.bundle.test.similar"
        writeFile(resourceRoot / "messages" / "Similar.properties", "$key=root")
        writeFile(dataDir / "messages" / "Similar_admin.properties", "$key=other-bundle")

        load("messages.Similar")

        assertEquals("root", render(key, Locale.of("admin")))
    }

    @Test
    fun `loading again replaces the earlier registration`() {
        val key = "surf.bundle.test.reload"
        writeFile(resourceRoot / "messages" / "Reload.properties", "$key=original")
        load("messages.Reload")
        writeFile(dataDir / "messages" / "Reload.properties", "$key=edited")

        load("messages.Reload")

        assertEquals("edited", render(key, Locale.ENGLISH))
    }

    @Test
    fun `bundles with the same path of different owners both register`() {
        val firstKey = "surf.bundle.test.owner.first"
        val secondKey = "surf.bundle.test.owner.second"
        val secondResourceRoot = (workDir / "classpath-second").createDirectories()
        val secondDataDir = (workDir / "data-second").createDirectories()
        writeFile(resourceRoot / "messages" / "Shared.properties", "$firstKey=first")
        writeFile(secondResourceRoot / "messages" / "Shared.properties", "$secondKey=second")

        load("messages.Shared")
        load("messages.Shared", String::class.java, secondResourceRoot, secondDataDir)

        assertEquals("first", render(firstKey, Locale.ENGLISH))
        assertEquals("second", render(secondKey, Locale.ENGLISH))
    }

    @Test
    fun `malformed data folder file fails with its name`() {
        val malformed = dataDir / "messages" / "Malformed.properties"
        writeFile(malformed, "surf.bundle.test.malformed=\\uZZZZ")

        val failure = assertFailsWith<IllegalStateException> { load("messages.Malformed") }

        assertTrue(
            failure.message.orEmpty().contains(malformed.toString()),
            "message does not name $malformed: ${failure.message}",
        )
    }

    private fun load(
        pathToBundle: String,
        owner: Class<*> = javaClass,
        resources: Path = resourceRoot,
        data: Path = dataDir,
    ) {
        URLClassLoader(arrayOf(resources.toUri().toURL()), javaClass.classLoader).use { loader ->
            SurfMessageBundle(owner, pathToBundle, data, loader).load()
        }
    }

    private fun render(key: String, locale: Locale): String? {
        val rendered = GlobalTranslator.render(Component.translatable(key), locale)

        return (rendered as? TextComponent)?.content()
    }

    private fun writeFile(file: Path, content: String) {
        file.parent.createDirectories()
        file.writeText("$content\n")
    }
}
