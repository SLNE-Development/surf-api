package dev.slne.surf.nats

import org.junit.jupiter.api.Test
import java.lang.classfile.Attributes
import java.lang.classfile.ClassFile
import kotlin.test.assertTrue

/**
 * `checkInternalApiUsage` only covers [InternalNatsApi] while the annotation class carries
 * surf-api's `InternalAPIMarker` in its bytecode. The marker class is not on the test classpath, so
 * the class file is read directly.
 */
class InternalNatsApiMarkerTest {

    @Test
    fun `InternalNatsApi carries InternalAPIMarker in bytecode`() {
        val resource = InternalNatsApi::class.java.getResourceAsStream("InternalNatsApi.class")
        val bytes = checkNotNull(resource).use { stream -> stream.readBytes() }
        val classModel = ClassFile.of().parse(bytes)
        val markers = classModel.findAttribute(Attributes.runtimeVisibleAnnotations())
            .map { attribute ->
                attribute.annotations().map { annotation -> annotation.className().stringValue() }
            }
            .orElse(emptyList())

        assertTrue(INTERNAL_API_MARKER in markers, markers.toString())
    }

    private companion object {
        const val INTERNAL_API_MARKER =
            "Ldev/slne/surf/api/shared/api/annotation/InternalAPIMarker;"
    }
}
