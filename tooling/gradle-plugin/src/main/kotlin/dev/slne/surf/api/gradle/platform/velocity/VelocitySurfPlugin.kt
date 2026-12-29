package dev.slne.surf.api.gradle.platform.velocity

import dev.slne.surf.api.gradle.generated.Constants
import dev.slne.surf.api.gradle.generators.pluginfiles.VelocityPluginFile
import dev.slne.surf.api.gradle.generators.pluginfiles.dto.VelocityPluginFileDto
import dev.slne.surf.api.gradle.platform.SurfApiPlatform
import dev.slne.surf.api.gradle.platform.common.CommonSurfPluginWithPluginFile
import dev.slne.surf.api.gradle.platform.common.testing.SurfTestingConfigurer
import dev.slne.surf.api.gradle.pluginclass.GeneratedPluginClass
import dev.slne.surf.api.gradle.util.pluginUrl
import org.gradle.api.Project
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.invoke
import org.jetbrains.kotlin.gradle.utils.COMPILE_ONLY

internal class VelocitySurfPlugin :
    CommonSurfPluginWithPluginFile<
        VelocitySurfExtension,
        VelocityPluginFile,
        VelocityPluginFileDto,
    >(
        "velocity",
        SurfApiPlatform.VELOCITY,
        "velocity-plugin.json",
        GeneratedPluginClass.VELOCITY_PLUGIN,
        "velocity-plugin",
    ) {

    override val extensionClass = VelocitySurfExtension::class.java
    override val dtoSerializer = VelocityPluginFileDto.serializer()

    override fun Project.configure0() {
        // Velocity brings its own fork of Brigadier in the same packages.
        configurations.configureEach {
            exclude(mapOf("group" to "com.mojang", "module" to "brigadier"))
        }

        dependencies {
            add(COMPILE_ONLY, Constants.VELOCITY_API)
        }
    }

    override fun Project.platformTestDependencies(extension: VelocitySurfExtension) {
        dependencies {
            add(SurfTestingConfigurer.TEST_IMPLEMENTATION, Constants.VELOCITY_API)
        }

        SurfTestingConfigurer.addSurfRuntimeLibraries(
            this,
            Constants.VELOCITY_RUNTIME_TEST_LIBRARIES,
        )
    }

    override fun createPluginFile(
        project: Project,
    ): VelocityPluginFile {
        return project.extensions.create<VelocityPluginFile>("velocityPluginFile").apply {
            id.convention(project.name.lowercase())
            name.convention(project.provider { project.name })
            version.convention(project.provider { project.version.toString() })
            description.convention(project.provider { project.description ?: "" })
            url.convention(project.pluginUrl())

            val ext = project.extensions.getByType(VelocitySurfExtension::class.java)
            val coreEnabled = ext.coreModule.map { true }.orElse(false)

            pluginDependencies {
                register("surf-api-velocity") {
                    optional.convention(false)
                    enabled.convention(true)
                }

                register("surf-core-velocity") {
                    optional.convention(false)
                    enabled.convention(coreEnabled)
                }
            }
        }
    }

    override fun createPluginFileDto(pluginFile: VelocityPluginFile): VelocityPluginFileDto {
        return VelocityPluginFileDto.fromFile(pluginFile)
    }
}