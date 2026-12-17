package dev.slne.surf.api.redis

import dev.slne.surf.api.serialization.SurfSerializerModule
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.contextual
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import java.net.URI
import java.util.*
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class RedisPluginContextTest {

    private val context = AnnotationConfigApplicationContext()
    private val pluginContext = RedisPluginContext(context, "demo")

    @AfterEach
    fun closeContext() {
        context.close()
    }

    @Test
    fun `a context without module beans yields an empty module`() {
        context.refresh()

        val module = pluginContext.serializersModule()

        assertNull(module.getContextual(URI::class))
    }

    @Test
    fun `module beans merge in order and a later module overrides an earlier one`() {
        context.register(OrderedModules::class.java)
        context.refresh()

        val module = pluginContext.serializersModule()

        assertSame(OrderedModules.later, module.getContextual(URI::class))
        assertNotNull(module.getContextual(UUID::class))
    }

    @Configuration
    class OrderedModules {

        @Bean
        @Order(2)
        fun laterModule(): SerializersModule = SerializersModule { contextual(later) }

        @Bean
        @Order(0)
        fun surfModule(): SerializersModule = SurfSerializerModule.all

        @Bean
        @Order(1)
        fun earlierModule(): SerializersModule = SerializersModule { contextual(earlier) }

        companion object {

            val earlier = PrefixedUriSerializer("earlier")
            val later = PrefixedUriSerializer("later")
        }
    }

    class PrefixedUriSerializer(private val prefix: String) : KSerializer<URI> {

        override val descriptor = PrimitiveSerialDescriptor("PrefixedUri", PrimitiveKind.STRING)

        override fun serialize(encoder: Encoder, value: URI) {
            encoder.encodeString("$prefix:$value")
        }

        override fun deserialize(decoder: Decoder): URI {
            return URI.create(decoder.decodeString().removePrefix("$prefix:"))
        }
    }
}
