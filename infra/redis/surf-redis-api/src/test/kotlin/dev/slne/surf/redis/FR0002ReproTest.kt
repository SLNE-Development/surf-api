package dev.slne.surf.redis

import dev.slne.surf.api.serialization.adventure.resourcepack.info.AdventureResourcePackInfoSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.modules.EmptySerializersModule
import kotlin.test.Test
import kotlin.test.assertFailsWith

/**
 * The Json of [RedisApi] rejects a UUID written as a 16-number array, as 3.x wrote it, with a
 * [SerializationException].
 */
class FR0002ReproTest {

    @Test
    fun `json of RedisApi rejects a nested uuid written as byte array by 3x`() {
        val json = RedisApi.createJson(EmptySerializersModule())
        val legacyValue = """{"id":[0,17,34,51,68,85,102,119,-120,-103,-86,-69,-52,-35,-18,-1],""" +
            """"uri":"https://example.invalid/pack.zip","hash":"hash"}"""

        assertFailsWith<SerializationException> {
            json.decodeFromString(AdventureResourcePackInfoSerializer, legacyValue)
        }
    }
}
