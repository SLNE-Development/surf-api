import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

class CheckShadowJarExcludesTest {

    private val excluded = listOf("com/mojang/brigadier")

    @Test
    fun `reports the classes of an excluded package and of its subpackages`() {
        val jar = jarWith(
            "com/mojang/brigadier/CommandDispatcher.class",
            "com/mojang/brigadier/tree/CommandNode.class",
            "demo/Plugin.class",
        )

        assertEquals(
            listOf(
                "com/mojang/brigadier/CommandDispatcher.class",
                "com/mojang/brigadier/tree/CommandNode.class",
            ),
            excludedClasses(jar, excluded),
        )
    }

    @Test
    fun `reports the classes that a multi-release jar holds for a newer version`() {
        val jar = jarWith("META-INF/versions/25/com/mojang/brigadier/Command.class")

        assertEquals(
            listOf("META-INF/versions/25/com/mojang/brigadier/Command.class"),
            excludedClasses(jar, excluded),
        )
    }

    @Test
    fun `reports nothing for other packages and for files that are no classes`() {
        val jar = jarWith(
            "com/mojang/brigadierx/Command.class",
            "dev/slne/libs/com/mojang/brigadier/Command.class",
            "com/mojang/brigadier/",
            "com/mojang/brigadier/LICENSE",
        )

        assertEquals(emptyList(), excludedClasses(jar, excluded))
    }

    private fun jarWith(vararg names: String): File {
        val file = File(
            createTempDirectory("excludes-check").toFile().apply { deleteOnExit() },
            "test.jar",
        )
        file.deleteOnExit()
        ZipOutputStream(file.outputStream()).use { zip ->
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                zip.closeEntry()
            }
        }

        return file
    }
}
