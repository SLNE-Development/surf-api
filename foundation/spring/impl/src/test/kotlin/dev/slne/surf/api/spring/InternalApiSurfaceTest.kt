package dev.slne.surf.api.spring

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.context.SurfContextManager
import kotlin.io.path.toPath
import kotlin.io.path.walk
import kotlin.jvm.internal.Reflection
import kotlin.reflect.KAnnotatedElement
import kotlin.reflect.KVisibility
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Keeps surf-api-spring-impl out of the public API: the module has no ABI dump, and standalone and
 * microservice projects compile against it.
 */
class InternalApiSurfaceTest {

    @Test
    fun `every public declaration of the module is internal api`() {
        val unmarked = mainClassNames()
            .flatMap(::unmarkedPublicDeclarations)
            .sorted()

        assertTrue(
            unmarked.isEmpty(),
            "Public declarations without @InternalSurfApi, which belong in a dumped module or " +
                "need the marker:\n${unmarked.joinToString("\n")}",
        )
    }

    private fun mainClassNames(): List<String> {
        val location = SurfContextManager::class.java.protectionDomain.codeSource.location
        val root = location.toURI().toPath()

        return root.walk()
            .map { root.relativize(it).joinToString(".") }
            .filter { it.endsWith(".class") }
            .map { it.removeSuffix(".class") }
            .filter { '$' !in it && !it.endsWith("-info") }
            .toList()
    }

    private fun unmarkedPublicDeclarations(className: String): List<String> {
        val type = Class.forName(className, false, javaClass.classLoader)

        return when (type.getAnnotation(Metadata::class.java)?.kind) {
            CLASS_KIND -> listOfNotNull(className.takeIf { isUnmarkedPublic(type) })
            FILE_FACADE_KIND -> unmarkedPublicMembers(type)
            else -> emptyList()
        }
    }

    private fun isUnmarkedPublic(type: Class<*>): Boolean {
        val kotlinType = type.kotlin
        val isPublic = kotlinType.visibility == KVisibility.PUBLIC

        return isPublic && !kotlinType.isMarked()
    }

    private fun unmarkedPublicMembers(facade: Class<*>): List<String> {
        val kotlinFile = Reflection.getOrCreateKotlinPackage(facade)

        return kotlinFile.members
            .filter { it.visibility == KVisibility.PUBLIC && !it.isMarked() }
            .map { "${facade.name}.${it.name}" }
    }

    private fun KAnnotatedElement.isMarked(): Boolean {
        return annotations.any { it.annotationClass == InternalSurfApi::class }
    }

    private companion object {
        const val CLASS_KIND = 1
        const val FILE_FACADE_KIND = 2
    }
}
