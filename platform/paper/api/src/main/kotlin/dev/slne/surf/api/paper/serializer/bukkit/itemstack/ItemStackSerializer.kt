package dev.slne.surf.api.paper.serializer.bukkit.itemstack

import dev.slne.surf.api.serialization.Base64InJsonByteArraySerializer
import dev.slne.surf.api.serialization.decodeOrThrow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ByteArraySerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.bukkit.inventory.ItemStack

/**
 * Serializes an [ItemStack] as the bytes of [ItemStack.serializeAsBytes], which are a Base64 string
 * in JSON.
 */
object ItemStackSerializer : KSerializer<ItemStack> {
    override val descriptor = SerialDescriptor(
        "surf.api.bukkit.ItemStack",
        ByteArraySerializer().descriptor,
    )

    override fun serialize(
        encoder: Encoder,
        value: ItemStack,
    ) {
        encoder.encodeSerializableValue(Base64InJsonByteArraySerializer, value.serializeAsBytes())
    }

    override fun deserialize(decoder: Decoder): ItemStack {
        val bytes = decoder.decodeSerializableValue(Base64InJsonByteArraySerializer)

        return decodeOrThrow("an item stack") { ItemStack.deserializeBytes(bytes) }
    }
}