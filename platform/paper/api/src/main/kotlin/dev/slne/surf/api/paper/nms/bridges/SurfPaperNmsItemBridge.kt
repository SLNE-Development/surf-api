package dev.slne.surf.api.paper.nms.bridges

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfApiBean
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import org.jetbrains.annotations.ApiStatus
import org.jetbrains.annotations.Range

@NmsUseWithCaution
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfPaperNmsItemBridge {
    fun setDefaultMaxStackSize(item: ItemType, maxStackSize: @Range(from = 1, to = 99) Int)

    fun getCreativeSearchItemOrderComparator(): Comparator<ItemStack?>

    /**
     * Writes [item] as uncompressed NBT that carries the server's data version, the content of
     * [ItemStack.serializeAsBytes] without its gzip stream.
     *
     * @throws IllegalStateException if the server cannot encode [item]
     */
    @InternalSurfApi
    fun serializeAsUncompressedNbt(item: ItemStack): ByteArray

    /**
     * Reads an item that [serializeAsUncompressedNbt] wrote. NBT of an older data version is
     * upgraded as [ItemStack.deserializeBytes] does it.
     *
     * @throws IllegalArgumentException if [bytes] carry a newer data version than the server's
     */
    @InternalSurfApi
    fun deserializeUncompressedNbt(bytes: ByteArray): ItemStack
}
