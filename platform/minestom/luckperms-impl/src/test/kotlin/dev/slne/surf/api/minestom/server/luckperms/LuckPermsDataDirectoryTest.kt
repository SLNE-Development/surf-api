package dev.slne.surf.api.minestom.server.luckperms

import dev.slne.surf.api.minestom.server.impl.PluginsDirectory
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.div
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LuckPermsDataDirectoryTest {

    private val previousProperty: String? = System.getProperty(PluginsDirectory.PROPERTY)

    @AfterTest
    fun restoreProperty() {
        if (previousProperty == null) {
            System.clearProperty(PluginsDirectory.PROPERTY)
        } else {
            System.setProperty(PluginsDirectory.PROPERTY, previousProperty)
        }
    }

    @Test
    fun `the data directory lies in the plugins directory the system property names`(
        @TempDir plugins: Path,
    ) {
        System.setProperty(PluginsDirectory.PROPERTY, plugins.toString())

        assertEquals(plugins / "luckperms", LuckPermsFeatureBuilder().dataDirectory)
    }

    @Test
    fun `the data directory lies in plugins without the system property`() {
        System.clearProperty(PluginsDirectory.PROPERTY)

        assertEquals(Path("plugins/luckperms"), LuckPermsFeatureBuilder().dataDirectory)
    }
}
