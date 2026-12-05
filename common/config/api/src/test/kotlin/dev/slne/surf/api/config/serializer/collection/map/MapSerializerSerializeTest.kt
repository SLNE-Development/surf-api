package dev.slne.surf.api.config.serializer.collection.map

import io.leangen.geantyref.TypeToken
import org.spongepowered.configurate.BasicConfigurationNode
import org.spongepowered.configurate.ConfigurationNode
import org.spongepowered.configurate.ConfigurationOptions
import org.spongepowered.configurate.serialize.SerializationException
import org.spongepowered.configurate.serialize.TypeSerializer
import org.spongepowered.configurate.serialize.TypeSerializerCollection
import java.lang.reflect.Type
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MapSerializerSerializeTest {

    private val mapType = object : TypeToken<Map<String, @JvmSuppressWildcards Int>>() {}
        .annotatedType
    private val intKeyMapType = object : TypeToken<Map<Int, @JvmSuppressWildcards Int>>() {}
        .annotatedType
    private val nameKeyMapType = object : TypeToken<Map<Name, @JvmSuppressWildcards Int>>() {}
        .annotatedType
    private val serializer = MapSerializer()

    @Test
    fun `an entry that failed to deserialize survives a save of the remaining entries`() {
        val node = nodeHolding("a" to 1, "b" to 2, "broken" to "not a number")
        val read = serializer.deserialize(mapType, node)

        serializer.serialize(mapType, read - "a", node)

        assertEquals(setOf<Any>("b", "broken"), node.childrenMap().keys)
        assertEquals("not a number", node.node("broken").raw())
    }

    @Test
    fun `an entry with an invalid key survives a save of an empty map`() {
        val node = nodeHolding("1" to 1, "abc" to 2)

        serializer.serialize(intKeyMapType, emptyMap<Int, Int>(), node)

        assertEquals(setOf<Any>("abc"), node.childrenMap().keys)
        assertEquals(2, node.node("abc").int)
    }

    @Test
    fun `an empty map removes every valid entry and keeps the invalid one`() {
        val node = nodeHolding("a" to 1, "broken" to "not a number")

        serializer.serialize(mapType, emptyMap<String, Int>(), node)

        assertEquals(setOf<Any>("broken"), node.childrenMap().keys)
    }

    @Test
    fun `an empty map written into a node without entries leaves an empty map node`() {
        val node = BasicConfigurationNode.root()

        serializer.serialize(mapType, emptyMap<String, Int>(), node)

        assertTrue(node.isMap)
        assertEquals(emptySet<Any>(), node.childrenMap().keys)
    }

    @Test
    fun `a null map leaves an empty map node`() {
        val node = BasicConfigurationNode.root()

        serializer.serialize(mapType, null, node)

        assertTrue(node.isMap)
        assertEquals(emptySet<Any>(), node.childrenMap().keys)
    }

    @Test
    fun `a map written into a scalar node replaces the scalar`() {
        val node = BasicConfigurationNode.root().set("scalar")

        serializer.serialize(mapType, mapOf("a" to 1), node)

        assertTrue(node.isMap)
        assertEquals(setOf<Any>("a"), node.childrenMap().keys)
        assertEquals(1, node.node("a").int)
    }

    @Test
    fun `a changed value overwrites the stored one and keeps the entry`() {
        val node = nodeHolding("a" to 1)

        serializer.serialize(mapType, mapOf("a" to 5), node)

        assertEquals(5, node.node("a").int)
    }

    @Test
    fun `an old child survives when the key of its entry fails to serialize`() {
        val serializers = TypeSerializerCollection.defaults()
            .childBuilder()
            .register(Name::class.java, ReadOnlyNameSerializer)
            .build()
        val options = ConfigurationOptions.defaults().serializers(serializers)
        val node = BasicConfigurationNode.root(options)
        node.node("k").set(1)

        serializer.serialize(nameKeyMapType, mapOf(Name("k") to 5), node)

        assertEquals(setOf<Any>("k"), node.childrenMap().keys)
        assertEquals(1, node.node("k").int)
    }

    private fun nodeHolding(vararg entries: Pair<String, Any>): ConfigurationNode {
        val node = BasicConfigurationNode.root()

        for ((key, value) in entries) {
            node.node(key).set(value)
        }

        return node
    }

    private data class Name(val value: String)

    private object ReadOnlyNameSerializer : TypeSerializer<Name> {
        override fun deserialize(type: Type, node: ConfigurationNode): Name {
            return Name(node.string.orEmpty())
        }

        override fun serialize(type: Type, obj: Name?, node: ConfigurationNode) {
            throw SerializationException("Name is read-only")
        }
    }
}
