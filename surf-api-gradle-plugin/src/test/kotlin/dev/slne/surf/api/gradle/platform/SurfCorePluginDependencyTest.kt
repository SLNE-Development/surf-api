package dev.slne.surf.api.gradle.platform

import dev.slne.surf.api.gradle.generators.pluginfiles.MinestomPluginFile
import dev.slne.surf.api.gradle.generators.pluginfiles.VelocityPluginFile
import dev.slne.surf.api.gradle.generators.pluginfiles.dto.MinestomPluginFileDto
import dev.slne.surf.api.gradle.generators.pluginfiles.dto.VelocityPluginFileDto
import dev.slne.surf.api.gradle.platform.minestom.MinestomSurfPlugin
import dev.slne.surf.api.gradle.platform.paper.plugin.PaperPluginSurfExtension
import dev.slne.surf.api.gradle.platform.paper.plugin.PaperPluginSurfPlugin
import dev.slne.surf.api.gradle.platform.velocity.VelocitySurfPlugin
import dev.slne.surf.api.gradle.util.registerRequired
import net.minecrell.pluginyml.paper.PaperPluginDescription
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.kotlin.dsl.getByType
import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * surf-core is no longer added by the gradle plugin. Projects declare its plugin dependency
 * themselves, and that declaration must end up in the descriptor as a required dependency.
 */
class SurfCorePluginDependencyTest {

    private fun project(plugin: Class<*>, configure: Project.() -> Unit): Project {
        val project = ProjectBuilder.builder().withName("example").build()
        @Suppress("UNCHECKED_CAST")
        project.plugins.apply(plugin as Class<org.gradle.api.Plugin<Project>>)
        project.configure()
        (project as ProjectInternal).evaluate()
        return project
    }

    private fun minestomDto(registerCore: Boolean) = project(MinestomSurfPlugin::class.java) {
        extensions.getByType<MinestomPluginFile>().apply {
            main.set("dev.slne.example.ExamplePlugin")
            if (registerCore) pluginDependencies.register("surf-core-minestom")
        }
    }.let { MinestomPluginFileDto.fromFile(it.extensions.getByType()) }

    private fun velocityDto(registerCore: Boolean) = project(VelocitySurfPlugin::class.java) {
        extensions.getByType<VelocityPluginFile>().apply {
            main.set("dev.slne.example.ExamplePlugin")
            if (registerCore) pluginDependencies.register("surf-core-velocity")
        }
    }.let { VelocityPluginFileDto.fromFile(it.extensions.getByType()) }

    private fun paperServerDependencies(registerCore: Boolean) =
        project(PaperPluginSurfPlugin::class.java) {
            extensions.getByType<PaperPluginSurfExtension>().apply {
                mainClass("dev.slne.example.ExamplePlugin")
                if (registerCore) serverDependencies { registerRequired("surf-core-paper") }
            }
        }.extensions.getByType<PaperPluginDescription>().serverDependencies

    @Test
    fun `minestom plugin registers surf-core-minestom as a required dependency`() {
        val dependencies = minestomDto(registerCore = true).dependencies.orEmpty()

        assertEquals(
            listOf(MinestomPluginFileDto.DependencyDto("surf-core-minestom", optional = false)),
            dependencies
        )
    }

    @Test
    fun `minestom plugin without surf-core has no surf-core dependency`() {
        assertTrue(minestomDto(registerCore = false).dependencies.orEmpty().none { it.id.startsWith("surf-core") })
    }

    @Test
    fun `velocity plugin registers surf-core-velocity as a required dependency`() {
        val dependencies = velocityDto(registerCore = true).dependencies.orEmpty()

        assertTrue(
            VelocityPluginFileDto.DependencyDto("surf-core-velocity", optional = false) in dependencies,
            dependencies.toString()
        )
    }

    @Test
    fun `velocity plugin without surf-core has no surf-core dependency`() {
        assertTrue(velocityDto(registerCore = false).dependencies.orEmpty().none { it.id.startsWith("surf-core") })
    }

    @Test
    fun `paper plugin registers surf-core-paper as a required server dependency`() {
        val dependency = paperServerDependencies(registerCore = true).findByName("surf-core-paper")

        assertNotNull(dependency)
        assertTrue(dependency.required)
    }

    @Test
    fun `paper plugin without surf-core has no surf-core dependency`() {
        assertFalse(paperServerDependencies(registerCore = false).any { it.name.startsWith("surf-core") })
    }
}
