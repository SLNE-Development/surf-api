package dev.slne.surf.api.config.impl

import dev.slne.surf.api.config.*
import dev.slne.surf.api.config.constraints.Range
import dev.slne.surf.api.config.migration.configMigrations
import dev.slne.surf.api.spring.SurfContexts
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.spongepowered.configurate.ConfigurateException
import org.spongepowered.configurate.objectmapping.ConfigSerializable
import org.spongepowered.configurate.objectmapping.meta.PostProcess
import org.spongepowered.configurate.serialize.SerializationException
import java.nio.file.Path
import kotlin.io.path.createDirectory
import kotlin.io.path.deleteExisting
import kotlin.io.path.readBytes
import kotlin.io.path.writeText
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class ConfigWriteValidationTest {

    @TempDir
    lateinit var folder: Path

    private val root = startConfigRoot()

    @AfterEach
    fun close() {
        SurfContexts.uninstall()
        root.close()
    }

    @Test
    fun `update rejects a value that violates a constraint`() {
        val file = folder.resolve("immutable.yml")
        ConfigHandles.open<Immutable>(file).use { handle ->
            val before = handle.value
            val written = file.readBytes()

            assertFailsWith<SerializationConfigException> {
                handle.update { current -> current.copy(size = 99) }
            }

            assertSame(before, handle.value)
            assertContentEquals(written, file.readBytes())
        }
    }

    @Test
    fun `update rejects a value that a post-processor refuses`() {
        val file = folder.resolve("immutable.yml")
        ConfigHandles.open<Immutable>(file).use { handle ->
            val before = handle.value
            val written = file.readBytes()

            assertFailsWith<SerializationConfigException> {
                handle.update { current -> current.copy(name = FORBIDDEN_NAME) }
            }

            assertSame(before, handle.value)
            assertContentEquals(written, file.readBytes())
        }
    }

    @Test
    fun `edit rejects a value that violates a constraint`() {
        val file = folder.resolve("mutable.yml")
        ConfigHandles.open<Mutable>(file).use { handle ->
            val before = handle.value
            val written = file.readBytes()

            assertFailsWith<SerializationConfigException> { handle.edit { size = 99 } }

            assertSame(before, handle.value)
            assertEquals(1, handle.value.size)
            assertContentEquals(written, file.readBytes())
        }
    }

    @Test
    fun `edit rejects a value that a post-processor refuses`() {
        val file = folder.resolve("mutable.yml")
        ConfigHandles.open<Mutable>(file).use { handle ->
            val before = handle.value
            val written = file.readBytes()

            assertFailsWith<SerializationConfigException> { handle.edit { name = FORBIDDEN_NAME } }

            assertSame(before, handle.value)
            assertEquals("default", handle.value.name)
            assertContentEquals(written, file.readBytes())
        }
    }

    @Test
    fun `save rejects a value that violates a constraint`() {
        val file = folder.resolve("mutable.yml")
        ConfigHandles.open<Mutable>(file).use { handle ->
            val before = handle.value
            val written = file.readBytes()
            before.size = 99

            assertFailsWith<SerializationConfigException> { handle.save() }

            assertSame(before, handle.value)
            assertContentEquals(written, file.readBytes())
        }
    }

    @Test
    fun `save rejects a value that a post-processor refuses`() {
        val file = folder.resolve("mutable.yml")
        ConfigHandles.open<Mutable>(file).use { handle ->
            val before = handle.value
            val written = file.readBytes()
            before.name = FORBIDDEN_NAME

            assertFailsWith<SerializationConfigException> { handle.save() }

            assertSame(before, handle.value)
            assertContentEquals(written, file.readBytes())
        }
    }

    @Test
    fun `edit runs on a copy that readers of the previous value never see`() {
        val file = folder.resolve("mutable.yml")
        ConfigHandles.open<Mutable>(file).use { handle ->
            val before = handle.value

            assertFailsWith<IllegalStateException> {
                handle.edit {
                    size = 5
                    error("abort")
                }
            }

            assertEquals(1, before.size)
            assertSame(before, handle.value)

            handle.edit { size = 7 }

            assertEquals(1, before.size)
            assertEquals(7, handle.value.size)
        }
    }

    @Test
    fun `an accepted edit is written to the file`() {
        val file = folder.resolve("mutable.yml")
        ConfigHandles.open<Mutable>(file).use { handle ->
            handle.edit { size = 4 }
            assertEquals(4, handle.value.size)
        }

        ConfigHandles.open<Mutable>(file).use { handle -> assertEquals(4, handle.value.size) }
    }

    @Test
    fun `a failed write throws a SaveConfigException and keeps the value`() {
        val file = folder.resolve("immutable.yml")
        ConfigHandles.open<Immutable>(file).use { handle ->
            val before = handle.value
            file.deleteExisting()
            file.createDirectory()

            assertFailsWith<SaveConfigException> { handle.update { it.copy(size = 2) } }
            assertFailsWith<SaveConfigException> { handle.save() }

            assertSame(before, handle.value)
        }
    }

    @Test
    fun `a failed edit write throws a SaveConfigException and keeps the value`() {
        val file = folder.resolve("mutable.yml")
        ConfigHandles.open<Mutable>(file).use { handle ->
            val before = handle.value
            file.deleteExisting()
            file.createDirectory()

            assertFailsWith<SaveConfigException> { handle.edit { size = 2 } }

            assertSame(before, handle.value)
            assertEquals(1, handle.value.size)
        }
    }

    @Test
    fun `reload of a file that does not match the class throws a SerializationConfigException`() {
        val file = folder.resolve("immutable.yml")
        ConfigHandles.open<Immutable>(file).use { handle ->
            val before = handle.value
            file.writeText("size: not-a-number\n")

            assertFailsWith<SerializationConfigException> { handle.reload() }

            assertSame(before, handle.value)
        }
    }

    @Test
    fun `reload with a failing migration throws a LoadConfigException`() {
        val file = folder.resolve("immutable.yml")
        val migrations = configMigrations<Immutable> {
            version(1) { node ->
                if (!node.node("poison").virtual()) throw ConfigurateException("broken migration")
            }
        }
        ConfigHandles.open(file, migrations = migrations).use { handle ->
            val before = handle.value
            file.writeText("size: 2\npoison: true\n")

            assertFailsWith<LoadConfigException> { handle.reload() }

            assertSame(before, handle.value)
        }
    }

    @Test
    fun `open throws a LoadConfigException when the folder of the file cannot be created`() {
        val blocker = folder.resolve("blocker")
        blocker.writeText("not a folder")

        assertFailsWith<LoadConfigException> {
            ConfigHandles.open<Immutable>(blocker.resolve("settings.yml"))
        }
    }

    @Test
    fun `open of a file that violates a constraint throws a SerializationConfigException`() {
        val file = folder.resolve("immutable.yml")
        file.writeText("size: 99\n")

        assertFailsWith<SerializationConfigException> { ConfigHandles.open<Immutable>(file) }
    }

    @Test
    fun `ConfigException is sealed over the load, serialization and save failures`() {
        val failure: ConfigException = LoadConfigException("failure")

        when (failure) {
            is LoadConfigException, is SerializationConfigException, is SaveConfigException -> Unit
        }
    }

    @ConfigSerializable
    data class Immutable(
        @field:Range(min = 0.0, max = 10.0) val size: Int = 1,
        val name: String = "default",
    ) {

        @PostProcess
        fun rejectForbiddenName() {
            if (name == FORBIDDEN_NAME) throw SerializationException("name is forbidden")
        }
    }

    @ConfigSerializable
    class Mutable {

        @field:Range(min = 0.0, max = 10.0)
        var size: Int = 1

        var name: String = "default"

        @PostProcess
        fun rejectForbiddenName() {
            if (name == FORBIDDEN_NAME) throw SerializationException("name is forbidden")
        }
    }

    private companion object {
        const val FORBIDDEN_NAME = "forbidden"
    }
}
