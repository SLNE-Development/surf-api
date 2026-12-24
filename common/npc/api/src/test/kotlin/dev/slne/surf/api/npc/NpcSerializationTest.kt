package dev.slne.surf.api.npc

import dev.slne.surf.api.serialization.SurfSerializerModule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import net.kyori.adventure.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals

class NpcSerializationTest {

    private val surfJson = Json { serializersModule = SurfSerializerModule.all }

    @Test
    fun `a location survives a round trip through JSON`() {
        val location = NpcLocation(
            worldKey = Key.key("lobby", "spawn"),
            x = 3.5,
            y = 41.0,
            z = -3.5,
            yaw = 135f,
            pitch = -10f,
        )

        val json = surfJson.encodeToString(location)

        assertEquals(location, surfJson.decodeFromString(json))
    }

    @Test
    fun `the JSON form of a location names its world by a readable key`() {
        val location = NpcLocation(worldKey = Key.key("lobby", "spawn"), x = 3.5, y = 41.0, z = -3.5)

        val json = surfJson.encodeToJsonElement(location).jsonObject

        assertEquals(JsonPrimitive("lobby:spawn"), json["worldKey"])
    }

    @Test
    fun `a skin survives a round trip through JSON`() {
        val skin = NpcSkin(value = "value", signature = "signature")

        val json = Json.encodeToString(skin)

        assertEquals(skin, Json.decodeFromString(json))
    }
}
