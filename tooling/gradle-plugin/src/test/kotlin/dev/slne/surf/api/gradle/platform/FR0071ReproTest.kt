package dev.slne.surf.api.gradle.platform

import dev.slne.surf.api.gradle.platform.core.CoreSurfPlugin
import dev.slne.surf.nats.gradle.SurfNatsPluginVersion
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * FR-0071: every surf-api coordinate the Gradle plugins added carried the unbounded dynamic
 * version `+`, so a build resolved the next major as soon as it was published.
 */
class FR0071ReproTest {

    private val pluginVersion = SurfNatsPluginVersion.VERSION

    private fun hasPluginVersion(notation: String): Boolean {
        return notation.substringAfterLast(':') == pluginVersion
    }

    @Test
    fun `platform notations carry the plugin version`() {
        val others = SurfApiPlatform.entries
            .map { it.dependency }
            .filterNot { hasPluginVersion(it) }

        assertTrue(
            others.isEmpty(),
            "surf-api coordinates must carry version $pluginVersion but these do not: " +
                others.joinToString(),
        )
    }

    @Test
    fun `dependencies the core plugin adds carry the plugin version`() {
        val project = ProjectBuilder.builder().build()
        project.plugins.apply(CoreSurfPlugin::class.java)
        (project as ProjectInternal).evaluate()

        val notations = project.surfApiDependencyNotations()
        val others = notations.filterNot { hasPluginVersion(it) }

        assertTrue(notations.isNotEmpty(), "the core plugin adds no surf-api dependency")
        assertTrue(
            others.isEmpty(),
            "surf-api dependencies must carry version $pluginVersion but these do not: " +
                others.joinToString(),
        )
    }

    private fun Project.surfApiDependencyNotations(): List<String> {
        return configurations
            .flatMap { configuration -> configuration.dependencies }
            .filter { it.group == "dev.slne.surf.api" }
            .map { "${it.group}:${it.name}:${it.version}" }
            .distinct()
    }
}
