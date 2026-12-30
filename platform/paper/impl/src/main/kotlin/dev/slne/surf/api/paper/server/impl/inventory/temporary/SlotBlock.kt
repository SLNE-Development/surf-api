package dev.slne.surf.api.paper.server.impl.inventory.temporary

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/**
 * The slots of one inventory, compressed together as one zlib stream.
 *
 * A block read from a player's data stays packed until [unpack]; writing it again copies it.
 *
 * @property size the length of the uncompressed block in bytes, as stored; [unpack] does not trust
 * it
 */
internal class SlotBlock(val size: Int, val compressed: ByteArray) {

    /**
     * Decompresses the block into the bytes of each slot; an empty array is an empty slot.
     *
     * @throws IOException if the stream is truncated, fails its checksum, does not unpack to
     * exactly [size] bytes or holds malformed slots
     */
    fun unpack(): List<ByteArray> {
        if (size < 0) throw IOException("Negative slot block size $size")

        val block = InflaterInputStream(ByteArrayInputStream(compressed)).use { input ->
            val block = input.readExactly(size)
            if (input.read() != -1) throw IOException("The slot block is larger than $size bytes")

            block
        }

        return DataInputStream(ByteArrayInputStream(block)).use { input ->
            input.readList { input.readBlob() }
        }
    }

    companion object {

        private const val BUFFER_SIZE = 8192

        fun pack(slots: List<ByteArray>): SlotBlock {
            val size = Int.SIZE_BYTES + slots.sumOf { Int.SIZE_BYTES + it.size }
            val block = ByteBuffer.allocate(size)
            block.putInt(slots.size)

            for (slot in slots) {
                block.putInt(slot.size)
                block.put(slot)
            }

            val compressed = ByteArrayOutputStream()
            val deflater = Deflater(Deflater.BEST_SPEED)

            try {
                DeflaterOutputStream(compressed, deflater, BUFFER_SIZE).use { output ->
                    output.write(block.array())
                }
            } finally {
                deflater.end()
            }

            return SlotBlock(size, compressed.toByteArray())
        }
    }
}
