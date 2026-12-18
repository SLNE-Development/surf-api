package dev.slne.surf.api.config

import dev.slne.surf.api.config.environment.EnvironmentVariableValidation
import dev.slne.surf.api.config.environment.EnvironmentVariableValidationException
import dev.slne.surf.api.config.type.ConfigDuration
import org.spongepowered.configurate.serialize.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Verifies the `throws` clauses that the config API declares in bytecode.
 */
class ThrowsDeclarationTest {

    private fun exceptionsOf(type: Class<*>, name: String): Set<Class<*>> {
        return type.declaredMethods
            .filter { method ->
                (method.name == name || method.name.startsWith("$name-")) && !method.isSynthetic
            }
            .flatMapTo(HashSet()) { method -> method.exceptionTypes.asList() }
    }

    @Test
    fun `reading or loading a handle declares load and serialization failures`() {
        assertEquals(
            setOf(LoadConfigException::class.java, SerializationConfigException::class.java),
            exceptionsOf(ConfigHandle::class.java, "getValue"),
        )
        assertEquals(
            setOf(LoadConfigException::class.java, SerializationConfigException::class.java),
            exceptionsOf(ConfigHandle::class.java, "load"),
        )
    }

    @Test
    fun `reloading a handle declares load, serialization and save failures`() {
        assertEquals(
            setOf(
                LoadConfigException::class.java,
                SerializationConfigException::class.java,
                SaveConfigException::class.java,
            ),
            exceptionsOf(ConfigHandle::class.java, "reload"),
        )
    }

    @Test
    fun `writing through a handle declares load, serialization and save failures`() {
        val expected = setOf(
            LoadConfigException::class.java,
            SerializationConfigException::class.java,
            SaveConfigException::class.java,
        )

        for (name in listOf("edit", "update", "save")) {
            assertEquals(expected, exceptionsOf(ConfigHandle::class.java, name), name)
        }
    }

    @Test
    fun `opening a file declares load and serialization failures`() {
        assertEquals(
            setOf(LoadConfigException::class.java, SerializationConfigException::class.java),
            exceptionsOf(ConfigHandles::class.java, "open"),
        )
    }

    @Test
    fun `duration parsing declares the serialization failure`() {
        val expected = setOf(SerializationException::class.java)

        assertEquals(expected, exceptionsOf(ConfigDuration.Companion::class.java, "parse"))
        assertEquals(expected, exceptionsOf(ConfigDuration.Companion::class.java, "format"))
    }

    @Test
    fun `a validation rule declares the validation failure`() {
        val expected = setOf(EnvironmentVariableValidationException::class.java)

        assertEquals(expected, exceptionsOf(EnvironmentVariableValidation::class.java, "require"))
        assertEquals(expected, exceptionsOf(Class.forName(VALIDATION_FILE_CLASS), "requireIn"))
    }

    private companion object {
        const val VALIDATION_FILE_CLASS =
            "dev.slne.surf.api.config.environment.EnvironmentVariableValidationKt"
    }
}
