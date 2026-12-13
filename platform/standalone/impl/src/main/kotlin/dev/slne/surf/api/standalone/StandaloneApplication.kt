package dev.slne.surf.api.standalone

import dev.slne.surf.api.spring.context.PluginDescriptor
import java.nio.file.Path

/**
 * The application that surf-api's standalone root context hosts next to surf-api itself.
 *
 * Passed to [SurfApiStandaloneBootstrap.bootstrap] and [SurfApiStandaloneBootstrap.adopt].
 *
 * @property name the application's name, as `ContextContributor`s, logs and startup timings see it
 * @property basePackages the packages [SurfApiStandaloneBootstrap.bootstrap] scans for components;
 * [SurfApiStandaloneBootstrap.adopt] only checks them against surf-api's own package, because the
 * caller registers the components. They must lie outside `dev.slne.surf.api`.
 * @property classLoader the loader that defined the application's classes
 * @property dataDirectory the folder where config handles read and write their files, or `null` if
 * the application has none, which fails the start if it declares `@SurfConfig` classes. It may not
 * exist yet.
 * @throws IllegalArgumentException if [basePackages] is empty
 */
class StandaloneApplication(
    val name: String,
    val basePackages: List<String>,
    val classLoader: ClassLoader,
    val dataDirectory: Path? = null,
) {
    init {
        require(basePackages.isNotEmpty()) { "Application '$name' declares no package to scan" }
    }

    internal fun toDescriptor(): PluginDescriptor {
        return PluginDescriptor(
            name = name,
            classLoader = classLoader,
            source = null,
            basePackages = basePackages,
            dataDirectory = dataDirectory,
        )
    }

    override fun toString(): String = "StandaloneApplication(name=$name)"
}
