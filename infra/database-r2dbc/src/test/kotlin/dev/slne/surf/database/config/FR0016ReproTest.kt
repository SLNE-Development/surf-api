package dev.slne.surf.database.config

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * Checks that loading without `database.yml` and without `SURF_DATABASE_*` credentials fails and
 * does not write the root login with the password `1234` into the file (FR-0016).
 */
class FR0016ReproTest {

    private val credentialVariables = listOf(
        DatabaseEnvironmentVariables.USERNAME,
        DatabaseEnvironmentVariables.PASSWORD,
    )

    @Test
    fun `unconfigured load does not fall back to the well-known root login`(@TempDir dir: Path) {
        assumeTrue(
            credentialVariables.all { name -> System.getenv(name) == null },
            "SURF_DATABASE_USERNAME and SURF_DATABASE_PASSWORD must be unset",
        )

        val failure = assertFailsWith<IllegalArgumentException> { DatabaseConfig.load(dir) }
        val message = failure.message.orEmpty()

        for (variable in credentialVariables) {
            assertContains(message, variable)
        }

        val file = dir.resolve(DatabaseConfig.FILE_NAME).readText()

        assertFalse("1234" in file, "database.yml was created with the password 1234:\n$file")
        assertFalse("root" in file, "database.yml was created with the username root:\n$file")
    }
}
