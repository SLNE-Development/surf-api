package dev.slne.surf.api.config.impl.handle.misplaced.eager

import dev.slne.surf.api.config.SurfConfig
import dev.slne.surf.api.config.constraints.NotBlank
import org.spongepowered.configurate.objectmapping.ConfigSerializable

/**
 * An eager config whose constraint sits on a type no factory covers.
 */
@ConfigSerializable
@SurfConfig("misplaced-eager.yml")
data class EagerMisplacedConfig(@field:NotBlank val size: Int = 1)
