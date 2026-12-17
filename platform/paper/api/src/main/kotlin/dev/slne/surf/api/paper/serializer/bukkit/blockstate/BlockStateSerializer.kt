package dev.slne.surf.api.paper.serializer.bukkit.blockstate

import dev.slne.surf.api.serialization.decodeOrThrow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.bukkit.Bukkit
import org.bukkit.block.BlockState

object BlockStateSerializer : KSerializer<BlockState> {
    override val descriptor = PrimitiveSerialDescriptor(
        "surf.api.bukkit.BlockState",
        PrimitiveKind.STRING,
    )

    override fun serialize(
        encoder: Encoder,
        value: BlockState,
    ) {
        encoder.encodeString(value.blockData.asString)
    }

    override fun deserialize(decoder: Decoder): BlockState {
        val blockData = decoder.decodeString()

        return decodeOrThrow("block data") { Bukkit.createBlockData(blockData).createBlockState() }
    }
}