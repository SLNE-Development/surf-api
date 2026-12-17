package dev.slne.surf.api.gradle.platform.velocity

import dev.slne.surf.api.gradle.platform.core.CoreSurfExtension
import dev.slne.surf.api.gradle.platform.core.DefaultSurfPluginClassSettings
import dev.slne.surf.api.gradle.platform.core.SurfPluginClassSettings
import org.gradle.api.model.ObjectFactory
import javax.inject.Inject

public open class VelocitySurfExtension @Inject constructor(
    objects: ObjectFactory,
) : CoreSurfExtension(objects),
    SurfPluginClassSettings by DefaultSurfPluginClassSettings(objects)
