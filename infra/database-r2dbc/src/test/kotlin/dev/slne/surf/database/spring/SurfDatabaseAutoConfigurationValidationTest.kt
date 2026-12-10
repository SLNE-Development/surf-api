package dev.slne.surf.database.spring

import dev.slne.surf.database.config.ConnectionDetails
import dev.slne.surf.database.config.DatabaseConfig
import dev.slne.surf.database.config.PoolConfig
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.BeanCreationException
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.support.registerBean
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * Checks that [SurfDatabaseAutoConfiguration] validates a [DatabaseConfig] bean of the application.
 * The start fails before a pool is opened, so nothing here connects to a database.
 */
class SurfDatabaseAutoConfigurationValidationTest {

    @Test
    fun `an application config with a lock timeout outside the valid range fails the start`() {
        val invalid = DatabaseConfig(
            credentials = ConnectionDetails(username = "surf"),
            pool = PoolConfig(
                timeouts = PoolConfig.Timeouts(
                    lockTimeoutMillis = 0,
                ),
            ),
        )

        val cause = startFailure(invalid)

        assertContains(cause.message.orEmpty(), "lockTimeoutMillis")
    }

    @Test
    fun `an application config without a username fails the start`() {
        val cause = startFailure(DatabaseConfig())

        assertContains(cause.message.orEmpty(), "SURF_DATABASE_USERNAME")
    }

    private fun startFailure(config: DatabaseConfig): IllegalArgumentException {
        val failure = assertFailsWith<BeanCreationException> {
            AnnotationConfigApplicationContext().apply {
                registerBean<DatabaseConfig> { config }
                register(SurfDatabaseAutoConfiguration::class.java)
                refresh()
            }
        }

        return assertIs<IllegalArgumentException>(failure.mostSpecificCause)
    }
}
