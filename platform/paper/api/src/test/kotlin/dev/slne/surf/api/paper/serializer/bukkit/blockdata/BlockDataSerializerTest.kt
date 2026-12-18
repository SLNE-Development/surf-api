package dev.slne.surf.api.paper.serializer.bukkit.blockdata

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.serialization.json.Json
import org.bukkit.Bukkit
import org.bukkit.block.data.BlockData
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * Pins the wire format of [BlockDataSerializer]: the block data string, as written by
 * `BlockData.asString`.
 */
class BlockDataSerializerTest {

    @BeforeEach
    fun installBukkit() {
        mockkStatic(Bukkit::class)
        every { Bukkit.createBlockData(any<String>()) } answers { blockData(firstArg()) }
    }

    @AfterEach
    fun uninstallBukkit() {
        unmockkStatic(Bukkit::class)
    }

    @Test
    fun `a block data string reads as block data`() {
        val written = "\"$BLOCK_DATA\""

        val blockData = Json.decodeFromString(BlockDataSerializer, written)

        assertEquals(BLOCK_DATA, blockData.asString)
    }

    @Test
    fun `block data writes the same string`() {
        val written = Json.encodeToString(BlockDataSerializer, blockData(BLOCK_DATA))

        assertEquals("\"$BLOCK_DATA\"", written)
    }

    private fun blockData(asString: String): BlockData {
        val blockData = mockk<BlockData>()
        every { blockData.asString } returns asString

        return blockData
    }

    private companion object {
        const val BLOCK_DATA = "minecraft:oak_stairs[facing=north,half=bottom,shape=straight]"
    }
}
