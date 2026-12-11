package dev.slne.surf.redis.codec

import io.netty.buffer.ByteBuf
import kotlin.reflect.KVisibility
import kotlin.test.Test
import kotlin.test.assertEquals

class RedisCodecHelperVisibilityTest {
    @Test
    fun `the var int, var long and utf8 string objects are internal`() {
        val helpers = listOf(RedisVarInt::class, RedisVarLong::class, RedisUtf8String::class)

        for (helper in helpers) {
            assertEquals(
                KVisibility.INTERNAL,
                helper.visibility,
                "visibility of ${helper.simpleName}",
            )
        }
    }

    @Test
    fun `the codec contract types stay public`() {
        val contractTypes = listOf(RedisCodec::class, RedisCodecException::class)

        for (type in contractTypes) {
            assertEquals(KVisibility.PUBLIC, type.visibility, "visibility of ${type.simpleName}")
        }
    }

    @Test
    fun `the byte buf extensions that replace the objects stay public`() {
        val extensions = listOf(
            ByteBuf::readVarInt,
            ByteBuf::writeVarInt,
            ByteBuf::readVarLong,
            ByteBuf::writeVarLong,
            ByteBuf::readString,
            ByteBuf::writeString,
        )

        for (extension in extensions) {
            assertEquals(
                KVisibility.PUBLIC,
                extension.visibility,
                "visibility of ${extension.name}",
            )
        }
    }
}
