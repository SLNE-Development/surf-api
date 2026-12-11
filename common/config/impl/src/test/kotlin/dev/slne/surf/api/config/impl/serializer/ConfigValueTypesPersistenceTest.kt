package dev.slne.surf.api.config.impl.serializer

import dev.slne.surf.api.config.ConfigHandles
import dev.slne.surf.api.config.impl.startConfigRoot
import dev.slne.surf.api.config.type.ConfigDuration
import dev.slne.surf.api.config.type.DurationOrDisabled
import dev.slne.surf.api.spring.SurfContexts
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.spongepowered.configurate.objectmapping.ConfigSerializable
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class ConfigValueTypesPersistenceTest {

    @TempDir
    lateinit var folder: Path

    private var root: AnnotationConfigApplicationContext? = null

    @AfterEach
    fun close() {
        SurfContexts.uninstall()
        root?.close()
    }

    @Test
    fun `editing a ConfigDuration through update persists the new value`() {
        root = startConfigRoot()
        val file = folder.resolve("timeouts.yml")

        ConfigHandles.open<Timeouts>(file).use { handle ->
            handle.update { timeouts -> timeouts.copy(timeout = ConfigDuration(5.minutes)) }
        }
        val reloaded = ConfigHandles.open<Timeouts>(file).use { handle -> handle.value }

        assertContains(file.readText(), "timeout: 5m")
        assertEquals(ConfigDuration(5.minutes), reloaded.timeout)
    }

    @Test
    fun `a ConfigDuration read from a file is written back with its spelling`() {
        root = startConfigRoot()
        val file = folder.resolve("timeouts.yml")
        file.writeText("timeout: 60s\n")

        ConfigHandles.open<Timeouts>(file).use { handle ->
            handle.save()

            assertEquals(ConfigDuration(1.minutes), handle.value.timeout)
        }

        assertContains(file.readText(), "timeout: 60s")
    }

    @Test
    fun `a DurationOrDisabled built with of persists through update`() {
        root = startConfigRoot()
        val file = folder.resolve("timeouts.yml")

        ConfigHandles.open<Timeouts>(file).use { handle ->
            assertEquals(DurationOrDisabled.DISABLED, handle.value.grace)

            handle.update { timeouts -> timeouts.copy(grace = DurationOrDisabled.of(90.seconds)) }
        }
        val reloaded = ConfigHandles.open<Timeouts>(file).use { handle -> handle.value }

        assertContains(file.readText(), "grace: 90s")
        assertEquals(DurationOrDisabled.of(90.seconds), reloaded.grace)
    }

    @ConfigSerializable
    data class Timeouts(
        val timeout: ConfigDuration = ConfigDuration(30.seconds),
        val grace: DurationOrDisabled = DurationOrDisabled.DISABLED,
    )
}
