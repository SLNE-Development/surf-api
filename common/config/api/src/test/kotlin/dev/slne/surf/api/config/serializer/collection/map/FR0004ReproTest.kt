package dev.slne.surf.api.config.serializer.collection.map

import io.leangen.geantyref.TypeToken
import org.spongepowered.configurate.BasicConfigurationNode
import org.spongepowered.configurate.ConfigurationNode
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Reproduces FR-0004: serializing a smaller map into a node that still holds the entries read
 * from the file must drop the removed entries, as `ConfigHandle.update` promises to persist the
 * current value.
 */
class FR0004ReproTest {

    private val mapType = object : TypeToken<Map<String, @JvmSuppressWildcards Int>>() {}
        .annotatedType

    @Test
    fun `serializing a map without an entry removes that entry from the reused node`() {
        val node = nodeHolding("a" to 1, "b" to 2)

        MapSerializer().serialize(mapType, mapOf("b" to 2), node)

        assertEquals(setOf<Any>("b"), node.childrenMap().keys)
    }

    @Test
    fun `a map shrunk and written back does not return its removed entry after a read`() {
        val node = nodeHolding("a" to 1, "b" to 2)
        val serializer = MapSerializer()

        serializer.serialize(mapType, mapOf("b" to 2), node)
        val reread = serializer.deserialize(mapType, node)

        assertEquals(mapOf("b" to 2), reread)
    }

    private fun nodeHolding(vararg entries: Pair<String, Int>): ConfigurationNode {
        val node = BasicConfigurationNode.root()

        for ((key, value) in entries) {
            node.node(key).set(value)
        }

        return node
    }
}
