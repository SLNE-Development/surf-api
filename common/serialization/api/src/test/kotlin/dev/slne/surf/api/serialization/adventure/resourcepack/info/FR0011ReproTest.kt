package dev.slne.surf.api.serialization.adventure.resourcepack.info

import dev.slne.surf.api.serialization.SurfSerializerModule
import dev.slne.surf.api.serialization.java.uuid.JavaUUIDStringSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.overwriteWith
import java.util.*
import kotlin.test.Test
import kotlin.test.assertFailsWith

/**
 * A Json that registers [JavaUUIDStringSerializer] as the contextual UUID serializer, as
 * surf-redis does, rejects a UUID written as a 16-number array with a [SerializationException].
 */
class FR0011ReproTest {

    private val redisLikeJson = Json {
        serializersModule = SurfSerializerModule.all.overwriteWith(
            SerializersModule {
                contextual(UUID::class, JavaUUIDStringSerializer)
            },
        )
    }

    @Test
    fun `a 3x payload with the id as byte array is rejected with a serialization exception`() {
        val legacyValue = """{"id":[0,17,34,51,68,85,102,119,-120,-103,-86,-69,-52,-35,-18,-1],""" +
            """"uri":"https://example.invalid/pack.zip","hash":"hash"}"""

        assertFailsWith<SerializationException> {
            redisLikeJson.decodeFromString(AdventureResourcePackInfoSerializer, legacyValue)
        }
    }
}
