package dev.slne.surf.api.serialization.adventure.component.decoration

import kotlinx.serialization.json.Json
import net.kyori.adventure.text.format.TextDecoration
import kotlin.test.Test
import kotlin.test.assertEquals

class AdventureTextDecorationSerializerTest {

    @Test
    fun `a decoration is written as its constant name`() {
        val json = Json.encodeToString(AdventureTextDecorationSerializer, TextDecoration.BOLD)

        assertEquals("\"BOLD\"", json)
    }

    @Test
    fun `a decoration round trips`() {
        for (decoration in TextDecoration.entries) {
            val json = Json.encodeToString(AdventureTextDecorationSerializer, decoration)

            assertEquals(decoration, Json.decodeFromString(AdventureTextDecorationSerializer, json))
        }
    }
}
