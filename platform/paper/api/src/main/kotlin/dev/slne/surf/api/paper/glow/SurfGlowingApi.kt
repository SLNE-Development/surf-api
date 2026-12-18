package dev.slne.surf.api.paper.glow

import dev.slne.surf.api.spring.SurfApiBean
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Location
import org.bukkit.block.Block
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.jetbrains.annotations.ApiStatus

@ApiStatus.NonExtendable
@SurfApiBean
interface SurfGlowingApi {
    fun makeGlowing(target: Entity, viewer: Player, color: NamedTextColor? = null)

    fun makeGlowing(block: Block, viewer: Player, color: NamedTextColor)
    fun makeGlowing(location: Location, viewer: Player, color: NamedTextColor)

    fun removeGlowing(target: Entity, viewer: Player)
    fun removeGlowing(targetId: Int, viewer: Player)

    fun removeGlowing(block: Block, viewer: Player)
    fun removeGlowing(location: Location, viewer: Player)
}
