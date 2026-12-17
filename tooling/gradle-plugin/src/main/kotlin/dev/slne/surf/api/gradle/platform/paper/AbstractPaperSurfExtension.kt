package dev.slne.surf.api.gradle.platform.paper

import dev.slne.surf.api.gradle.platform.core.CoreSurfExtension
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.property

public abstract class AbstractPaperSurfExtension(
    objects: ObjectFactory,
) : CoreSurfExtension(objects) {
    public val useCanvasMc: Property<Boolean> = objects.property<Boolean>().convention(false)

    public fun useCanvasMc() {
        useCanvasMc.set(true)
        useCanvasMc.finalizeValue()
    }
}
