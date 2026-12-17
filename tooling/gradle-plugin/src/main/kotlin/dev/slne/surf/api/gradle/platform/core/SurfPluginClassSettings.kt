package dev.slne.surf.api.gradle.platform.core

import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.property

/**
 * The settings of an extension for a platform plugin: how the build generates and verifies the
 * plugin's main class and bootstrapper.
 *
 * The Paper plugin, Velocity and Minestom plugin extensions implement it. The core, standalone,
 * raw Paper and Minestom server extensions do not, because those projects are not plugins.
 */
public interface SurfPluginClassSettings {
    /**
     * The package the generated classes live in: the main class, the Paper bootstrapper and the
     * Paper library loader. The plugin's component scan starts there as well.
     *
     * Applies only to generated classes. When the build script names the class the runtime scans
     * from (the Paper bootstrapper, the Velocity or Minestom main class), the scan starts at that
     * class's package and this property is ignored.
     *
     * Defaults to the longest common package of the plugin's own source files. Set it when the
     * sources share no package or only one that belongs to surf-api itself (`dev.slne`,
     * `dev.slne.surf`, `dev.slne.surf.api`). The build warns when the package does not contain
     * every source package.
     */
    public val basePackage: Property<String>

    /**
     * Whether the build generates the plugin's main class, and for Paper the bootstrapper.
     *
     * Turn it off for a module that applies the platform plugin only for its dependencies and
     * is not a plugin itself. The build then generates no class, and writes no Velocity or Minestom
     * plugin file and no Minestom service entry unless the build script names a main class. A Paper
     * descriptor takes its main class and bootstrapper from the build script alone.
     */
    public val generatePluginClass: Property<Boolean>

    /**
     * Whether the build checks that a main class or bootstrapper named in the build script extends
     * the surf base class of the platform. The generated classes need no check.
     */
    public val verifyPluginClasses: Property<Boolean>

    /**
     * Whether the plugin jar may contain Spring. surf-api ships Spring; a plugin that bundles its
     * own copy fails `checkNoBundledSpring` unless this is set.
     */
    public val allowBundledSpring: Property<Boolean>
}

internal class DefaultSurfPluginClassSettings(objects: ObjectFactory) : SurfPluginClassSettings {
    override val basePackage: Property<String> = objects.property()
    override val generatePluginClass: Property<Boolean> = objects.property<Boolean>()
        .convention(true)
    override val verifyPluginClasses: Property<Boolean> = objects.property<Boolean>()
        .convention(true)
    override val allowBundledSpring: Property<Boolean> = objects.property<Boolean>()
        .convention(false)
}
