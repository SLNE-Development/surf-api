package dev.slne.surf.api.gradle.platform.paper.raw

import dev.slne.surf.api.gradle.platform.paper.AbstractPaperSurfExtension
import org.gradle.api.model.ObjectFactory
import javax.inject.Inject

public open class RawPaperSurfExtension @Inject constructor(objects: ObjectFactory) :
    AbstractPaperSurfExtension(objects) {
}