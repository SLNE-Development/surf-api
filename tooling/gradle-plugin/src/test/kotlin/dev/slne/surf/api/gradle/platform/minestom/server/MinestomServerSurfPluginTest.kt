package dev.slne.surf.api.gradle.platform.minestom.server

import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import com.github.jengelman.gradle.plugins.shadow.transformers.Log4j2PluginsCacheFileTransformer
import com.github.jengelman.gradle.plugins.shadow.transformers.PropertiesFileTransformer
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.*

class MinestomServerSurfPluginTest {

    private val project = ProjectBuilder.builder().build().also {
        it.plugins.apply(MinestomServerSurfPlugin::class.java)
    }

    @Test
    fun `shaded configuration is resolvable but not consumable`() {
        val shaded = project.configurations.getByName("shaded")

        assertTrue(shaded.isCanBeResolved)
        assertFalse(shaded.isCanBeConsumed)
        assertNotNull(shaded.description)
    }

    @Test
    fun `runtimeOnly extends shaded`() {
        val shaded = project.configurations.getByName("shaded")

        assertTrue(shaded in project.configurations.getByName("runtimeOnly").extendsFrom)
    }

    @Test
    fun `third-party libraries are downloaded and surf modules shaded by default`() {
        val extension = project.extensions.getByType<MinestomServerSurfExtension>()

        assertEquals(MinestomLibraryMode.DOWNLOAD_THIRD_PARTY, extension.libraryMode.get())
    }

    @Test
    fun `server jar merges the Spring registries and the Log4j plugin cache`() {
        val transformers = project.tasks.named<ShadowJar>("shadowJar").get().transformers.get()
        val mergedProperties = transformers.filterIsInstance<PropertiesFileTransformer>()
            .flatMap { it.paths.get() }

        assertTrue(mergedProperties.any { "META-INF/spring.factories" in it })
        assertTrue(mergedProperties.any { "META-INF/spring.handlers" in it })
        assertTrue(transformers.any { it is Log4j2PluginsCacheFileTransformer })
    }
}
