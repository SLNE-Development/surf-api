package dev.slne.surf.api.gradle.platform.core

import org.gradle.api.model.ObjectFactory
import org.gradle.kotlin.dsl.property
import javax.inject.Inject

/**
 * The extension of the platform-independent core plugin, `surfCoreApi`.
 */
public open class CoreModuleSurfExtension @Inject constructor(objects: ObjectFactory) :
    CoreSurfExtension(objects) {
    internal val withSurfCommandUpstream = objects.property<Boolean>().convention(false)

    /**
     * Adds `surf-api-command-upstream` at `compileOnly`, with CommandAPI and Brigadier.
     *
     * Use it in a module shared by a Paper and a Velocity plugin that calls `SurfCommandUtil`, the
     * `awaiting` helpers or CommandAPI directly. The code runs only where the platform ships
     * CommandAPI, so a Minestom or standalone runtime must never load it.
     */
    public fun withSurfCommandUpstream() {
        withSurfCommandUpstream.set(true)
        withSurfCommandUpstream.finalizeValue()
    }
}
