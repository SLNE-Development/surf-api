package dev.slne.surf.api.paper.serializer

import kotlinx.serialization.KSerializer
import java.lang.reflect.Modifier
import java.nio.file.Path
import kotlin.io.path.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Discovers every serializer object in the Paper serializer package and checks its serial name.
 */
class PaperSerialNamesTest {

    @Test
    fun `every serial name follows surf-api-area-Type`() {
        val misnamed = paperSerializers()
            .map { serializer -> serializer.descriptor.serialName }
            .filterNot { serialName -> SERIAL_NAME.matches(serialName) }

        assertEquals(emptyList(), misnamed)
    }

    @Test
    fun `the discovery finds the serializers`() {
        val serialNames = paperSerializers().map { serializer -> serializer.descriptor.serialName }

        assertTrue("surf.api.bukkit.Location" in serialNames, serialNames.toString())
        assertTrue("surf.api.bukkit.Player" in serialNames, serialNames.toString())
    }

    private fun paperSerializers(): List<KSerializer<*>> {
        val classLoader = SurfPaperSerializerModule::class.java.classLoader
        val codeSource = SurfPaperSerializerModule::class.java.protectionDomain.codeSource
        val classesRoot = codeSource.location.toURI().toPath()
        check(classesRoot.isDirectory()) { "Expected a classes directory, got $classesRoot" }

        return classesRoot
            .resolve(PACKAGE_DIRECTORY)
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
        const val PACKAGE_DIRECTORY = "dev/slne/surf/api/paper/serializer"

        val SERIAL_NAME = Regex("surf\\.api(\\.[a-z][a-z0-9]*)+(\\.[A-Z][A-Za-z0-9]*)+")
    }
}
