package dev.slne.surf.nats.types

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ByteArraySerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlin.test.*

class ProtoWrapperSerializerTest {

    @Serializable
    private data class Structured(val name: String)

    @Serializable
    private enum class Mode {
        FIRST,
        SECOND,
    }

    @Serializable
    @JvmInline
    private value class Name(val value: String)

    @Serializable
    @JvmInline
    private value class WrappedStructure(val value: Structured)

    private fun <T : Any> wrap(inner: KSerializer<T>): ProtoWrapperSerializer<T> {
        return ProtoWrapperSerializer(SERIAL_NAME, inner)
    }

    private fun <T : Any> assertRejected(inner: KSerializer<T>) {
        val exception = assertFailsWith<IllegalArgumentException> { wrap(inner) }

        assertContains(exception.message.orEmpty(), SERIAL_NAME)
        assertContains(exception.message.orEmpty(), inner.descriptor.serialName)
    }

    @Test
    fun `string inner writes field 1`() {
        assertEquals("0a03616263", encodeHex(wrap(String.serializer()), "abc"))
    }

    @Test
    fun `numeric inner writes field 1`() {
        assertEquals("0805", encodeHex(wrap(Int.serializer()), 5))
    }

    @Test
    fun `byte array inner writes field 1`() {
        val serializer = wrap(ByteArraySerializer())

        assertEquals("0a020102", encodeHex(serializer, byteArrayOf(1, 2)))
        assertContentEquals(byteArrayOf(1, 2), decodeHex(serializer, "0a020102"))
    }

    @Test
    fun `enum inner writes field 1`() {
        val serializer = wrap(Mode.serializer())

        assertEquals("0801", encodeHex(serializer, Mode.SECOND))
        assertEquals(Mode.SECOND, decodeHex(serializer, "0801"))
    }

    @Test
    fun `inline value class over a string is accepted`() {
        assertEquals("0a03616263", encodeHex(wrap(Name.serializer()), Name("abc")))
    }

    @Test
    fun `class inner is rejected`() {
        assertRejected(Structured.serializer())
    }

    @Test
    fun `list inner is rejected`() {
        assertRejected(ListSerializer(String.serializer()))
    }

    @Test
    fun `map inner is rejected`() {
        assertRejected(MapSerializer(String.serializer(), Int.serializer()))
    }

    @Test
    fun `object inner is rejected`() {
        assertRejected(Unit.serializer())
    }

    @Test
    fun `inline value class over a structure is rejected`() {
        assertRejected(WrappedStructure.serializer())
    }

    private companion object {
        const val SERIAL_NAME = "test.v1.Wrapper"
    }
}
