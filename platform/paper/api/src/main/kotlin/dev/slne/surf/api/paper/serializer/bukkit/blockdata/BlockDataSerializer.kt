package dev.slne.surf.api.paper.serializer.bukkit.blockdata

import dev.slne.surf.api.serialization.decodeOrThrow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.bukkit.Bukkit
import org.bukkit.block.data.BlockData

object BlockDataSerializer : KSerializer<BlockData> {
    override val descriptor = PrimitiveSerialDescriptor(
        "surf.api.bukkit.BlockData",
        PrimitiveKind.STRING,
    )

    override fun serialize(
        encoder: Encoder,
        value: BlockData,
    ) {
        encoder.encodeString(value.asString)
    }

    override fun deserialize(decoder: Decoder): BlockData {
        val blockData = decoder.decodeString()

        return decodeOrThrow("block data") { Bukkit.createBlockData(blockData) }
    }
}