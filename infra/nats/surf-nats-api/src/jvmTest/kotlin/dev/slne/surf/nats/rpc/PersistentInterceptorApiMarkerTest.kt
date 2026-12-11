package dev.slne.surf.nats.rpc

import dev.slne.surf.nats.NatsClient
import org.junit.jupiter.api.Test
import java.lang.classfile.AttributedElement
import java.lang.classfile.Attributes
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassModel
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The persistent interceptor SPI is reserved for surf-microservice-reliability, so every
 * declaration that exposes it carries `@InternalNatsApi`, which ABI validation excludes. The marker
 * has binary retention, so the class files are read directly.
 */
class PersistentInterceptorApiMarkerTest {

    private fun parse(type: Class<*>): ClassModel {
        val resource = type.name.substringAfterLast('.') + ".class"
        val bytes = checkNotNull(type.getResourceAsStream(resource)).use { it.readBytes() }

        return ClassFile.of().parse(bytes)
    }

    private fun markers(element: AttributedElement): List<String> {
        return element.findAttribute(Attributes.runtimeInvisibleAnnotations())
            .map { attribute ->
                attribute.annotations().map { annotation -> annotation.className().stringValue() }
            }
            .orElse(emptyList())
    }

    @Test
    fun `interceptor types are internal API`() {
        val types = listOf(
            NatsPersistentInterceptor::class.java,
            NatsPersistentCall::class.java,
            NatsPersistentReply::class.java,
            NatsPersistentReply.Companion::class.java,
        )

        for (type in types) {
            assertTrue(INTERNAL_API in markers(parse(type)), type.name)
        }
    }

    @Test
    fun `registerService overloads taking an interceptor are internal API`() {
        val facade = Class.forName("dev.slne.surf.nats.NatsClientExtensionsKt")
        val overloads = listOf(NatsClient::class.java, facade)
            .flatMap { type -> parse(type).methods() }
            .filter { method ->
                method.methodName().equalsString("registerService") &&
                    INTERCEPTOR_TYPE in method.methodType().stringValue()
            }

        assertEquals(2, overloads.size)

        for (overload in overloads) {
            assertTrue(INTERNAL_API in markers(overload), overload.toString())
        }
    }

    private companion object {
        const val INTERNAL_API = "Ldev/slne/surf/nats/InternalNatsApi;"
        const val INTERCEPTOR_TYPE = "Ldev/slne/surf/nats/rpc/NatsPersistentInterceptor;"
    }
}
