package dev.slne.surf.api.gradle.platform.minestom

import dev.slne.surf.api.gradle.platform.core.CoreSurfExtension
import dev.slne.surf.api.gradle.platform.core.DefaultSurfPluginClassSettings
import dev.slne.surf.api.gradle.platform.core.SurfPluginClassSettings
import org.gradle.api.model.ObjectFactory
import javax.inject.Inject

public open class MinestomSurfExtension @Inject constructor(
    objects: ObjectFactory,
) : CoreSurfExtension(objects),
    SurfPluginClassSettings by DefaultSurfPluginClassSettings(objects)
