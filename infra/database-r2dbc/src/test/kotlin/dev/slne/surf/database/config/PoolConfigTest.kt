package dev.slne.surf.database.config

import dev.slne.surf.api.config.ConfigHandles
import dev.slne.surf.api.config.type.number.IntOr
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertContains
import kotlin.test.assertEquals

class PoolConfigTest {

    @Test
    fun theDefaultInitialSizeIsOne() {
        assertEquals(1, PoolConfig.Sizing().resolvedInitialSize)
    }

    @Test
    fun configuredInitialSizeWins() {
        assertEquals(5, PoolConfig.Sizing(initialSize = IntOr.Default(5)).resolvedInitialSize)
    }

    @Test
    fun aGeneratedFileNamesTheDefaultInsteadOfItsNumber(@TempDir dir: Path) {
        val file = dir.resolve("pool.yml")

        val sizing = ConfigHandles.open<PoolConfig>(file).use { handle -> handle.value.sizing }

        assertContains(file.readText(), "initial-size: default")
        assertEquals(1, sizing.resolvedInitialSize)
    }

    @Test
    fun aNumberInTheFileIsKept(@TempDir dir: Path) {
        val file = dir.resolve("pool.yml")
        file.writeText("sizing:\n  initial-size: 10\n")

        val sizing = ConfigHandles.open<PoolConfig>(file).use { handle -> handle.value.sizing }

        assertEquals(10, sizing.resolvedInitialSize)
    }
}
