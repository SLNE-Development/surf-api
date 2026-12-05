/*
 * This file is part of surf-api.
 *
 * surf-api is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * surf-api is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Portions of this file are derived from “CustomBlockData”
 * by mfnalex – https://github.com/mfnalex/CustomBlockData –
 * licensed under the GNU General Public License v3.0 only.
 *
 * Copyright (c) 2025 twisti-dev and contributors
 */
package dev.slne.surf.api.paper.server.impl.pdc.block

import dev.slne.surf.api.paper.pdc.block.CustomBlockPersistentDataContainer
import dev.slne.surf.api.paper.pdc.block.pdc
import dev.slne.surf.api.paper.server.plugin
import net.kyori.adventure.key.Key
import org.bukkit.Chunk
import org.bukkit.NamespacedKey
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataAdapterContext
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType

/**
 * Stores the data of [block] as a nested container in its chunk's persistent data container.
 *
 * Holds only the block and the key derived from it: every call resolves the chunk and reads or
 * rewrites the block's entry there, so all instances for one block share their data.
 */
class CustomBlockData(val block: Block) : CustomBlockPersistentDataContainer {
    override val chunk: Chunk get() = block.chunk

    private val key = getKey(block)

    private fun read(): PersistentDataContainer = readFrom(chunk.persistentDataContainer)

    private fun readFrom(chunkPdc: PersistentDataContainer): PersistentDataContainer {
        return chunkPdc.get(key, PersistentDataType.TAG_CONTAINER)
            ?: chunkPdc.adapterContext.newPersistentDataContainer()
    }

    private inline fun write(change: (PersistentDataContainer) -> Unit) {
        val chunkPdc = chunk.persistentDataContainer
        val blockPdc = readFrom(chunkPdc)

        change(blockPdc)
        BlockPdcManager.markDirty(this)

        if (blockPdc.isEmpty) {
            chunkPdc.remove(key)
        } else {
            chunkPdc.set(key, PersistentDataType.TAG_CONTAINER, blockPdc)
        }
    }

    override fun clear() {
        BlockPdcManager.markDirty(this)
        chunk.persistentDataContainer.remove(key)
    }

    override fun copyTo(block: Block) {
        copyTo(block.pdc(), true)
    }

    override fun <P : Any, C : Any> set(
        key: NamespacedKey,
        type: PersistentDataType<P, C>,
        value: C,
    ) {
        write { blockPdc -> blockPdc.set(key, type, value) }
    }

    override fun remove(key: NamespacedKey) {
        write { blockPdc -> blockPdc.remove(key) }
    }

    override fun readFromBytes(bytes: ByteArray, clear: Boolean) {
        write { blockPdc -> blockPdc.readFromBytes(bytes, clear) }
    }

    override fun <P : Any, C : Any> has(
        key: NamespacedKey,
        type: PersistentDataType<P, C>,
    ): Boolean {
        return read().has(key, type)
    }

    override fun has(key: NamespacedKey): Boolean {
        return read().has(key)
    }

    override fun <P : Any, C : Any> get(
        key: NamespacedKey,
        type: PersistentDataType<P, C>,
    ): C? {
        return read().get(key, type)
    }

    override fun <P : Any, C : Any> getOrDefault(
        key: NamespacedKey,
        type: PersistentDataType<P, C>,
        defaultValue: C,
    ): C {
        return read().getOrDefault(key, type, defaultValue)
    }

    override fun getPrimitiveStorageType(key: Key): PersistentDataType<*, *>? {
        return read().getPrimitiveStorageType(key)
    }

    override fun getKeys(): Set<NamespacedKey> {
        return read().keys
    }

    override fun isEmpty(): Boolean {
        return read().isEmpty
    }

    override fun copyTo(other: PersistentDataContainer, replace: Boolean) {
        val source = read()

        if (other is CustomBlockData) {
            other.write { targetPdc -> source.copyTo(targetPdc, replace) }
        } else {
            source.copyTo(other, replace)
        }
    }

    override fun getAdapterContext(): PersistentDataAdapterContext {
        return chunk.persistentDataContainer.adapterContext
    }

    override fun serializeToBytes(): ByteArray {
        return read().serializeToBytes()
    }

    override fun getSize(): Int {
        return read().size
    }

    companion object {
        fun getKey(block: Block): NamespacedKey {
            return getKey(block.x, block.y, block.z)
        }

        fun getKey(blockX: Int, blockY: Int, blockZ: Int): NamespacedKey {
            return NamespacedKey(plugin, "x${blockX and 15}y${blockY}z${blockZ and 15}")
        }
    }
}