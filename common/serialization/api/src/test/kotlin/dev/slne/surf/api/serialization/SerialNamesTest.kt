package dev.slne.surf.api.serialization

import kotlinx.serialization.KSerializer
import java.lang.reflect.Modifier
import java.nio.file.Path
import kotlin.io.path.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Discovers every serializer object that the module ships and checks its serial name.
 */
class SerialNamesTest {

    @Test
    fun `every serial name follows surf-api-area-Type`() {
        val misnamed = surfSerializers()
            .map { serializer -> serializer.descriptor.serialName }
            .filterNot { serialName -> SERIAL_NAME.matches(serialName) }

        assertEquals(emptyList(), misnamed)
    }

    @Test
    fun `the discovery finds the serializers`() {
        val serialNames = surfSerializers().map { serializer -> serializer.descriptor.serialName }

        assertTrue("surf.api.java.datetime.zone.ZoneId" in serialNames, serialNames.toString())
        assertTrue("surf.api.sponge.Vector4f" in serialNames, serialNames.toString())
    }

    private fun surfSerializers(): List<KSerializer<*>> {
        val classLoader = SurfSerializerModule::class.java.classLoader
        val codeSource = SurfSerializerModule::class.java.protectionDomain.codeSource
        val classesRoot = codeSource.location.toURI().toPath()
        check(classesRoot.isDirectory()) { "Expected a classes directory, got $classesRoot" }

        return classesRoot
            .walk()
            .filter { path -> path.extension == "class" }
            .map { path -> className(classesRoot, path) }
            .map { name -> Class.forName(name, false, classLoader) }
            .filter { type -> KSerializer::class.java.isAssignableFrom(type) }
            .filter { type -> Modifier.isPublic(type.modifiers) }
            .mapNotNull { type -> type.fields.firstOrNull { field -> field.name == "INSTANCE" } }
            .map { field -> field.get(null) as KSerializer<*> }
            .toList()
    }

    private fun className(root: Path, classFile: Path): String {
        return classFile
            .relativeTo(root)
            .toString()
            .removeSuffix(".class")
            .replace('\\', '.')
            .replace('/', '.')
    }

    private companion object {
        val SERIAL_NAME = Regex("surf\\.api(\\.[a-z][a-z0-9]*)+(\\.[A-Z][A-Za-z0-9]*)+")
    }
}
