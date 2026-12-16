package dev.slne.surf.api.paper.serializer.bukkit

import dev.slne.surf.api.paper.serializer.bukkit.location.LocationSerializer
import dev.slne.surf.api.paper.serializer.bukkit.offlineplayer.OfflinePlayerSerializer
import dev.slne.surf.api.paper.serializer.bukkit.player.PlayerSerializer
import dev.slne.surf.api.serialization.java.uuid.JavaUUIDStringSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.contextual
import kotlin.test.Test
import kotlin.test.assertFailsWith

/**
 * A format that registers [JavaUUIDStringSerializer], as surf-redis does, rejects a Location,
 * OfflinePlayer or Player whose UUID is a 16-number array with a [SerializationException] before
 * Bukkit is consulted.
 */
class FR0050ReproTest {

    private val redisJson = Json {
        ignoreUnknownKeys = true
        namingStrategy = JsonNamingStrategy.SnakeCase
        encodeDefaults = true
        serializersModule = SerializersModule { contextual(JavaUUIDStringSerializer) }
    }

    @Test
    fun `a location written by 3x is rejected with a serialization exception`() {
        val legacyJson = """{"world_uuid":$LEGACY_UUID,""" +
            """"x":1.0,"y":2.0,"z":3.0,"yaw":4.0,"pitch":5.0}"""

        assertFailsWith<SerializationException> {
            redisJson.decodeFromString(LocationSerializer, legacyJson)
        }
    }

    @Test
    fun `an offline player written by 3x is rejected with a serialization exception`() {
        assertFailsWith<SerializationException> {
            redisJson.decodeFromString(OfflinePlayerSerializer, LEGACY_UUID)
        }
    }

    @Test
    fun `a player written by 3x is rejected with a serialization exception`() {
        assertFailsWith<SerializationException> {
            redisJson.decodeFromString(PlayerSerializer, LEGACY_UUID)
        }
    }

    private companion object {
        const val LEGACY_UUID = "[0,17,34,51,68,85,102,119,-120,-103,-86,-69,-52,-35,-18,-1]"
    }
}
