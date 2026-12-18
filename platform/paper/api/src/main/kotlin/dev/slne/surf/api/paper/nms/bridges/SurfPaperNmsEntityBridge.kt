@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.nms.bridges

import dev.jorel.commandapi.exceptions.WrapperCommandSyntaxException
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.spring.SurfApiBean
import io.papermc.paper.math.FinePosition
import net.kyori.adventure.nbt.CompoundBinaryTag
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.jetbrains.annotations.ApiStatus

@NmsUseWithCaution
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfPaperNmsEntityBridge {

    @Throws(WrapperCommandSyntaxException::class)
    fun createEntityByNbt(world: World, type: EntityType, pos: FinePosition, tag: CompoundBinaryTag)

    fun setId(entity: Entity, id: Int)

    fun getById(world: World, id: Int): Entity?

    /**
     * Serialises [rootVehicle] and all of its passengers into bytes for [restoreVehicle].
     *
     * Must be called on the thread that owns the entity.
     *
     * @throws IllegalArgumentException if the server refuses to save [rootVehicle] as a root:
     * it is itself a passenger, it was killed or discarded, it is not persistent
     * ([Entity.isPersistent] is `false`) or its type cannot be serialised
     */
    fun captureVehicleNbt(rootVehicle: Entity): ByteArray

    fun restoreVehicle(
        world: World,
        nbt: ByteArray,
        position: FinePosition,
        yaw: Float,
        pitch: Float,
    ): Entity?
}
