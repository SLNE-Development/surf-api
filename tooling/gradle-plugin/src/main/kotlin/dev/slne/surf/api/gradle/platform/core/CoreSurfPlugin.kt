package dev.slne.surf.api.gradle.platform.core

import dev.slne.surf.api.gradle.generated.Constants
import dev.slne.surf.api.gradle.platform.SurfApiPlatform
import dev.slne.surf.api.gradle.platform.common.CommonSurfPlugin
import dev.slne.surf.api.gradle.platform.common.testing.SurfTestingConfigurer
import org.gradle.api.Project
import org.jetbrains.kotlin.gradle.utils.COMPILE_ONLY

internal abstract class AbstractCoreSurfPlugin<E : CoreSurfExtension>(
    platformName: String, platform: SurfApiPlatform,
) : CommonSurfPlugin<E>(platformName, platform) {
    init {
        relocatePackage(
            from = "net.kyori.adventure.nbt",
            to = "kyori.nbt",
            excludes = listOf("net.kyori.adventure.nbt.api.**"),
        )
    }

    final override fun Project.afterEvaluated0(extension: E) {
        afterEvaluated1(extension)
    }

    protected open fun Project.afterEvaluated1(extension: E) {
    }
}

internal class CoreSurfPlugin :
    AbstractCoreSurfPlugin<CoreModuleSurfExtension>("core", SurfApiPlatform.CORE) {
    override val extensionClass = CoreModuleSurfExtension::class.java

    override fun Project.platformTestDependencies(extension: CoreModuleSurfExtension) {
        dependencies.add(
            SurfTestingConfigurer.TEST_RUNTIME_ONLY,
            SurfApiPlatform.STANDALONE.dependency,
        )
    }

    override fun Project.afterEvaluated1(extension: CoreModuleSurfExtension) {
        if (!extension.withSurfCommandUpstream.get()) return

        dependencies.add(COMPILE_ONLY, COMMAND_UPSTREAM)

        if (extension.testing.enabled.get()) {
            dependencies.add(SurfTestingConfigurer.TEST_IMPLEMENTATION, COMMAND_UPSTREAM)
        }
    }

    private companion object {
        const val COMMAND_UPSTREAM =
            "dev.slne.surf.api:surf-api-command-upstream:${Constants.SURF_API_VERSION}"
    }
}
