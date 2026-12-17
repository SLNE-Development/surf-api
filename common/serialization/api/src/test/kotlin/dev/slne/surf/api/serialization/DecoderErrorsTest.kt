@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization

import dev.slne.surf.api.serialization.adventure.book.AdventureBookSerializer
import dev.slne.surf.api.serialization.adventure.bossbar.AdventureBossBarSerializer
import dev.slne.surf.api.serialization.adventure.component.AdventureComponentSerializer
import dev.slne.surf.api.serialization.adventure.key.AdventureKeySerializer
import dev.slne.surf.api.serialization.adventure.resourcepack.info.AdventureResourcePackInfoSerializer
import dev.slne.surf.api.serialization.adventure.sound.AdventureSoundSerializer
import dev.slne.surf.api.serialization.adventure.title.AdventureTitleSerializer
import dev.slne.surf.api.serialization.java.crypt.publickey.PublicKeySerializer
import dev.slne.surf.api.serialization.java.datetime.date.local.LocalDateSerializer
import dev.slne.surf.api.serialization.java.datetime.datetime.ldt.LocalDateTimeSerializer
import dev.slne.surf.api.serialization.java.datetime.datetime.offset.OffsetDateTimeSerializer
import dev.slne.surf.api.serialization.java.datetime.datetime.zdt.ZonedDateTimeSerializer
import dev.slne.surf.api.serialization.java.datetime.time.local.LocalTimeSerializer
import dev.slne.surf.api.serialization.java.datetime.zone.id.ZonedIdSerializer
import dev.slne.surf.api.serialization.java.datetime.zone.offset.ZoneOffsetSerializer
import dev.slne.surf.api.serialization.java.ip.ipv4.Inet4AddressSerializer
import dev.slne.surf.api.serialization.java.ip.ipv6.Inet6AddressSerializer
import dev.slne.surf.api.serialization.java.number.bigdecimal.BigDecimalSerializer
import dev.slne.surf.api.serialization.java.number.bigint.BigIntegerSerializer
import dev.slne.surf.api.serialization.java.uri.URISerializer
import dev.slne.surf.api.serialization.java.url.URLSerializer
import dev.slne.surf.api.serialization.java.uuid.JavaUUIDSerializer
import dev.slne.surf.api.serialization.java.uuid.JavaUUIDStringSerializer
import dev.slne.surf.api.serialization.spongepowered.math.matrix.m2d.SpongeMatrix2dSerializer
import dev.slne.surf.api.serialization.spongepowered.math.matrix.m3f.SpongeMatrix3fSerializer
import dev.slne.surf.api.serialization.spongepowered.math.matrix.m4d.SpongeMatrix4dSerializer
import dev.slne.surf.api.serialization.spongepowered.math.matrix.mnd.SpongeMatrixNdSerializer
import dev.slne.surf.api.serialization.spongepowered.math.quaternion.qnd.SpongeQuaterniondSerializer
import dev.slne.surf.api.serialization.spongepowered.math.vector.v2d.SpongeVector2dSerializer
import dev.slne.surf.api.serialization.spongepowered.math.vector.v2f.SpongeVector2fSerializer
import dev.slne.surf.api.serialization.spongepowered.math.vector.v3i.SpongeVector3iSerializer
import dev.slne.surf.api.serialization.spongepowered.math.vector.v4l.SpongeVector4lSerializer
import kotlinx.serialization.*
import kotlinx.serialization.cbor.Cbor
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * JSON wraps whatever a custom serializer throws into a `SerializationException`, so these inputs
 * go through CBOR, which passes the exception on unchanged.
 */
class DecoderErrorsTest {

    @Serializable
    private class Empty

    @Serializable
    private class DateOnly(val date: Long)

    @Serializable
    private class TimeOnly(val time: Long)

    @Serializable
    private class TitleOnly(val title: String)

    @Serializable
    private class NameOnly(val name: String)

    @Serializable
    private class BossBarParts(
        val name: String,
        val progress: Float,
        val color: String,
        val overlay: String,
    )

    @Serializable
    private class HashOnly(val hash: String)

    @Serializable
    private class NameAndSource(val name: String, val source: String)

    @Serializable
    private class FadeIn(@SerialName("fade_in") val fadeIn: String)

    @Serializable
    private class AlgorithmOnly(val algorithm: String)

    @Serializable
    private class EncodedOnly(val encoded: ByteArray)

    @Serializable
    private class AlgorithmAndEncoded(val algorithm: String, val encoded: ByteArray)

    private val component = """{"text":"a"}"""

    @Test
    fun `every decoder rejects malformed input with a SerializationException`() {
        val wrongOutcomes = malformedInputs().mapIndexedNotNull { index, (serializer, input) ->
            val thrown = runCatching { Cbor.decodeFromByteArray(serializer, input) }
                .exceptionOrNull()

            if (thrown is SerializationException) {
                null
            } else {
                "#$index ${serializer.descriptor.serialName}: ${thrown ?: "no exception"}"
            }
        }

        assertEquals(emptyList(), wrongOutcomes)
    }

    private inline fun <reified T> cbor(value: T): ByteArray {
        return Cbor.encodeToByteArray(value)
    }

    private fun malformedInputs(): List<Pair<KSerializer<*>, ByteArray>> {
        return listOf(
            OffsetDateTimeSerializer to cbor(1_700_000_000L),
            ZonedDateTimeSerializer to cbor("2026-11-21T13:37:42"),
            LocalDateSerializer to cbor(Long.MAX_VALUE),
            LocalTimeSerializer to cbor(-1L),
            ZonedIdSerializer to cbor("Nowhere/Land"),
            ZoneOffsetSerializer to cbor("not an offset"),
            LocalDateTimeSerializer to cbor(DateOnly(1)),
            LocalDateTimeSerializer to cbor(TimeOnly(1)),
            AdventureBookSerializer to cbor(TitleOnly(component)),
            AdventureBossBarSerializer to cbor(NameOnly(component)),
            AdventureBossBarSerializer to cbor(BossBarParts(component, 2f, "RED", "PROGRESS")),
            AdventureComponentSerializer to cbor("{"),
            AdventureKeySerializer to cbor("Not A Key"),
            AdventureResourcePackInfoSerializer to cbor(HashOnly("abc")),
            AdventureSoundSerializer to cbor(NameAndSource("minecraft:a", "MASTER")),
            AdventureTitleSerializer to cbor(TitleOnly(component)),
            AdventureTitleSerializer.AdventureTitleTimes to cbor(FadeIn("nope")),
            PublicKeySerializer to cbor(AlgorithmAndEncoded("RSA", byteArrayOf(1, 2, 3))),
            PublicKeySerializer to cbor(AlgorithmAndEncoded("Nope", byteArrayOf(1, 2, 3))),
            PublicKeySerializer to cbor(EncodedOnly(byteArrayOf(1, 2, 3))),
            PublicKeySerializer to cbor(AlgorithmOnly("RSA")),
            Inet4AddressSerializer to cbor("::1"),
            Inet6AddressSerializer to cbor("127.0.0.1"),
            BigDecimalSerializer to cbor(Empty()),
            BigIntegerSerializer to cbor("abc"),
            URISerializer to cbor("not a uri"),
            URLSerializer to cbor("relative/path"),
            URLSerializer to cbor("nope://host/path"),
            JavaUUIDSerializer to cbor(byteArrayOf(1, 2, 3)),
            JavaUUIDStringSerializer to cbor("not a uuid"),
            JavaUUIDStringSerializer to cbor("z".repeat(32)),
            SpongeVector2fSerializer to cbor(floatArrayOf(1f)),
            SpongeVector2dSerializer to cbor(doubleArrayOf(1.0, 2.0, 3.0)),
            SpongeVector3iSerializer to cbor(intArrayOf(1, 2)),
            SpongeVector4lSerializer to cbor(longArrayOf(1)),
            SpongeMatrix2dSerializer to cbor(doubleArrayOf(1.0)),
            SpongeMatrix3fSerializer to cbor(floatArrayOf(1f)),
            SpongeMatrix4dSerializer to cbor(doubleArrayOf(1.0)),
            SpongeMatrixNdSerializer to cbor(doubleArrayOf(1.0, 2.0, 3.0)),
            SpongeQuaterniondSerializer to cbor(doubleArrayOf(1.0)),
        )
    }
}
