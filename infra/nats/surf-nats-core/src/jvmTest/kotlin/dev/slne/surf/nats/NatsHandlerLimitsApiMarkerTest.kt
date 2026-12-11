package dev.slne.surf.nats

import org.junit.jupiter.api.Test
import java.lang.classfile.Attributes
import java.lang.classfile.ClassFile
import kotlin.test.assertTrue

/**
 * Checks that [NatsHandlerLimits] carries `@InternalNatsApi` in its class file.
 *
 * The marker has binary retention, so the test reads the class file instead of using reflection.
 */
class NatsHandlerLimitsApiMarkerTest {

    @Test
    fun `handler limits are internal API`() {
        val resource = NatsHandlerLimits::class.java.simpleName + ".class"
        val bytes = checkNotNull(NatsHandlerLimits::class.java.getResourceAsStream(resource))
            .use { stream -> stream.readBytes() }
        val markers = ClassFile.of().parse(bytes)
            .findAttribute(Attributes.runtimeInvisibleAnnotations())
            .map { attribute ->
                attribute.annotations().map { annotation -> annotation.className().stringValue() }
            }
            .orElse(emptyList())

        assertTrue(INTERNAL_API in markers, markers.toString())
    }

    private companion object {
        const val INTERNAL_API = "Ldev/slne/surf/nats/InternalNatsApi;"
    }
}
