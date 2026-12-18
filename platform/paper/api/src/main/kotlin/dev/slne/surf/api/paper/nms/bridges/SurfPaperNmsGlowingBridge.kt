package dev.slne.surf.api.paper.nms.bridges

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import org.bukkit.entity.Entity
import org.jetbrains.annotations.ApiStatus

@NmsUseWithCaution
@ApiStatus.NonExtendable
interface SurfPaperNmsGlowingBridge {

    fun getCurrentFlags(entity: Entity): Byte
}
