package dev.slne.surf.api.config.impl.handle.mapentries

import dev.slne.surf.api.config.SurfConfig
import org.spongepowered.configurate.objectmapping.ConfigSerializable

/**
 * A YAML config holding a map, to follow removed and invalid entries through a save.
 */
@ConfigSerializable
@SurfConfig("roster.yml")
data class RosterConfig(val entries: Map<String, @JvmSuppressWildcards Int> = emptyMap())
