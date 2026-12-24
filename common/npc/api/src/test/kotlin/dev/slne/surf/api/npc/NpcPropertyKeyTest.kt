package dev.slne.surf.api.npc

import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import net.kyori.adventure.key.Key
import kotlin.reflect.typeOf
import kotlin.test.*

class NpcPropertyKeyTest {

    private val key = Key.key("shop", "id")

    @Test
    fun `a key carries the type and the serializer of its values`() {
        val propertyKey = npcPropertyKey<List<String?>>(key)

        assertEquals(typeOf<List<String?>>(), propertyKey.type)
        assertEquals("kotlin.collections.ArrayList", propertyKey.serializer.descriptor.serialName)
    }

    @Test
    fun `a given serializer is used`() {
        val propertyKey = npcPropertyKey(key, Int.serializer())

        assertSame(Int.serializer(), propertyKey.serializer)
    }

    @Test
    fun `keys with the same key are equal whatever their type`() {
        val text = npcPropertyKey<String>(key)
        val number = npcPropertyKey<Int>(key)

        assertEquals<NpcPropertyKey<*>>(text, number)
        assertEquals(text.hashCode(), number.hashCode())
        assertNotEquals(text, npcPropertyKey<String>(Key.key("shop", "name")))
    }

    @Test
    fun `a type without a serializer fails with a message that names it`() {
        val failure = assertFailsWith<SerializationException> {
            npcPropertyKey<Unserializable>(key)
        }

        val message = assertNotNull(failure.message)
        assertContains(message, "Unserializable")
        assertContains(message, "@Serializable")
    }

    private class Unserializable
}
