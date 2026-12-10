package dev.slne.surf.nats.rpc.payload

import dev.slne.surf.nats.InternalNatsApi
import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * Collects the bytes written to it up to [limit] and drops the collected bytes once more arrive.
 *
 * The object store reads the chunks that the object metadata announces, so a link or manipulated
 * metadata can deliver more than the size that was checked beforehand. This sink keeps the heap
 * use of a read within [limit] regardless. Not thread-safe.
 */
@InternalNatsApi
internal class LimitedPayloadSink(private val limit: Long) : OutputStream() {
    private var buffer: ByteArrayOutputStream? = ByteArrayOutputStream()

    /**
     * The number of bytes written so far, including the dropped ones.
     */
    var size = 0L
        private set

    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        size += len
        if (size > limit) {
            buffer = null
        } else {
            buffer?.write(b, off, len)
        }
    }

    /**
     * Returns the written bytes, or `null` when [size] exceeds the limit.
     */
    fun toByteArrayOrNull(): ByteArray? = buffer?.toByteArray()
}
