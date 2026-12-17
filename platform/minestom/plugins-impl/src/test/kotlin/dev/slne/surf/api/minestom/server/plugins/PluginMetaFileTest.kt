package dev.slne.surf.api.minestom.server.plugins

import dev.slne.surf.api.minestom.plugin.PluginDependency
import dev.slne.surf.api.minestom.server.plugins.impl.PluginDiscovery
import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PluginMetaFileTest {

    @Test
    fun `a minimal file takes the defaults`() {
        val meta = PluginDiscovery.parse("""{ "id": "shop", "main": "example.Shop" }""")

        assertEquals("shop", meta.id)
        assertEquals("example.Shop", meta.main)
        assertEquals("shop", meta.name)
        assertEquals("unknown", meta.version)
        assertEquals("", meta.description)
        assertNull(meta.url)
        assertEquals(emptyList<String>(), meta.authors)
        assertEquals(emptyList<PluginDependency>(), meta.dependencies)
    }

    @Test
    fun `a full file is read property by property`() {
        val meta = PluginDiscovery.parse(
            """
            {
              "id": "shop",
              "main": "example.Shop",
              "name": "Shop",
              "version": "2.1.0",
              "description": "Sells things",
              "url": "https://example.com",
              "authors": ["red", "blue"],
              "dependencies": [
                { "id": "core" },
                { "id": "chat", "optional": true }
              ]
            }
            """.trimIndent(),
        )

        assertEquals("Shop", meta.name)
        assertEquals("2.1.0", meta.version)
        assertEquals("Sells things", meta.description)
        assertEquals("https://example.com", meta.url)
        assertEquals(listOf("red", "blue"), meta.authors)
        assertEquals(listOf("core", "chat"), meta.dependencies.map { it.id })
        assertFalse(meta.dependencies[0].optional)
        assertTrue(meta.dependencies[1].optional)
    }

    @Test
    fun `unknown keys are ignored`() {
        val meta = PluginDiscovery.parse(
            """{ "id": "shop", "main": "example.Shop", "api-version": 3 }""",
        )

        assertEquals("shop", meta.id)
    }

    @Test
    fun `an invalid id is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            PluginDiscovery.parse("""{ "id": "Shop", "main": "example.Shop" }""")
        }
    }

    @Test
    fun `a missing main class is rejected`() {
        assertThrows(SerializationException::class.java) {
            PluginDiscovery.parse("""{ "id": "shop" }""")
        }
    }
}
