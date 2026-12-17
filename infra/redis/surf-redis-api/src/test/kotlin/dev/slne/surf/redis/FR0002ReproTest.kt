package dev.slne.surf.redis

import dev.slne.surf.api.serialization.SurfSerializerModule
import dev.slne.surf.api.serialization.adventure.resourcepack.info.AdventureResourcePackInfoSerializer
import dev.slne.surf.api.serialization.java.uuid.JavaUUIDSerializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.modules.EmptySerializersModule
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.contextual
import java.net.URI
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * The Json of [RedisApi] rejects a UUID written as a 16-number array, as 3.x wrote it, with a
 * [SerializationException], and merges a plugin's serializers module over the surf-api defaults.
 */
class FR0002ReproTest {

    private val uuid = UUID.fromString("00112233-4455-6677-8899-aabbccddeeff")

    @Test
    fun `json of RedisApi rejects a nested uuid written as byte array by 3x`() {
        val json = RedisApi.createJson(EmptySerializersModule())
        val legacyValue = """{"id":[0,17,34,51,68,85,102,119,-120,-103,-86,-69,-52,-35,-18,-1],""" +
            """"uri":"https://example.invalid/pack.zip","hash":"hash"}"""

        assertFailsWith<SerializationException> {
            json.decodeFromString(AdventureResourcePackInfoSerializer, legacyValue)
        }
    }

    @Test
    fun `json of RedisApi accepts a plugin module that contains the surf serializers`() {
        val json = RedisApi.createJson(SurfSerializerModule.all)

        assertEquals(
            """"00112233-4455-6677-8899-aabbccddeeff"""",
            json.encodeToString(uuid),
        )
    }

    @Test
    fun `a plugin module overrides a contextual surf serializer`() {
        val pluginModule = SerializersModule {
            contextual(PrefixedUriSerializer)
        }
        val json = RedisApi.createJson(pluginModule)

        assertEquals(""""custom:a"""", json.encodeToString(URI.create("a")))
    }

    @Test
    fun `a plugin module cannot replace the uuid as string serializer`() {
        val pluginModule = SerializersModule {
            contextual(JavaUUIDSerializer)
        }
        val json = RedisApi.createJson(pluginModule)

        assertEquals(
            """"00112233-4455-6677-8899-aabbccddeeff"""",
            json.encodeToString(uuid),
        )
    }

    private object PrefixedUriSerializer : KSerializer<URI> {

        override val descriptor = PrimitiveSerialDescriptor("PrefixedUri", PrimitiveKind.STRING)

        override fun serialize(encoder: Encoder, value: URI) {
            encoder.encodeString("custom:$value")
        }

        override fun deserialize(decoder: Decoder): URI {
            return URI.create(decoder.decodeString().removePrefix("custom:"))
        }
    }
}
