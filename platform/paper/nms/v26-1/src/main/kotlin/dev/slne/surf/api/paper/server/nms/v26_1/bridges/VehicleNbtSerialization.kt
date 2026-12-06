package dev.slne.surf.api.paper.server.nms.v26_1.bridges

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.NbtUtils
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

internal fun deserializeTagFromBytes(data: ByteArray): CompoundTag {
    try {
        return NbtIo.readCompressed(ByteArrayInputStream(data), NbtAccounter.unlimitedHeap())
    } catch (ex: IOException) {
        throw RuntimeException(ex)
    }
}

internal fun serializeTagToBytes(compound: CompoundTag): ByteArray {
    try {
        NbtUtils.addCurrentDataVersion(compound)
        val baos = ByteArrayOutputStream()
        NbtIo.writeCompressed(compound, baos)

        return baos.toByteArray()
    } catch (ex: IOException) {
        throw RuntimeException(ex)
    }
}
