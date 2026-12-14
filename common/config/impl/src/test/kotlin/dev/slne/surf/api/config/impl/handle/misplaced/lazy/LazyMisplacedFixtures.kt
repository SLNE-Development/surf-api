package dev.slne.surf.api.config.impl.handle.misplaced.lazy

import dev.slne.surf.api.config.SurfConfig
import dev.slne.surf.api.config.constraints.NotBlank
import org.spongepowered.configurate.objectmapping.ConfigSerializable

/**
 * A lazy config whose constraint sits on a type no factory covers.
 */
@ConfigSerializable
@SurfConfig("misplaced-lazy.yml", lazy = true)
data class LazyMisplacedConfig(@field:NotBlank val size: Int = 1)
