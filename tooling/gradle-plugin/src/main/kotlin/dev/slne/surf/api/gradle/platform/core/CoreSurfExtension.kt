package dev.slne.surf.api.gradle.platform.core

import dev.slne.surf.api.gradle.SurfCoreModules
import dev.slne.surf.api.gradle.platform.common.CommonSurfExtension
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.kotlin.dsl.listProperty
import javax.inject.Inject

public open class CoreSurfExtension @Inject constructor(objects: ObjectFactory) :
    CommonSurfExtension(objects) {
    public val authors: ListProperty<String> = objects.listProperty<String>()
        .convention(listOf("SLNE Development"))

    public fun withCoreCommon() {
        coreModule.set(SurfCoreModules.COMMON)
    }

    public fun withCorePaper() {
        coreModule.set(SurfCoreModules.PAPER)
    }

    public fun withCoreVelocity() {
        coreModule.set(SurfCoreModules.VELOCITY)
    }

    public fun withCoreMinestom() {
        coreModule.set(SurfCoreModules.MINESTOM)
    }
}
