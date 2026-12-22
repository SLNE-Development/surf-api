package dev.slne.surf.microservice.runtime.logging

import dev.slne.surf.microservice.runtime.ProbeJvm
import org.apache.logging.log4j.LogManager
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Verifies that the bundled `log4j2.xml` silences the server errors the MariaDB driver logs, and
 * nothing else of the driver.
 */
class DriverLoggingTest {

    @Test
    fun `a server error of the database driver is not logged`() {
        assertEquals("ERROR", configuredLevel("$DRIVER_PACKAGE.message.server.ErrorPacket"))
    }

    @Test
    fun `other warnings of the database driver are logged`() {
        assertEquals("INFO", configuredLevel("$DRIVER_PACKAGE.client.SimpleClient"))
    }

    /**
     * Reads the level in a new JVM, since loading the configuration creates `log/latest.log` in the
     * working directory.
     */
    private fun configuredLevel(loggerName: String): String {
        val result = ProbeJvm.run(LoggerLevelProbe::class.java, listOf(loggerName))
        check(result.exitCode == 0) { "The probe JVM failed: ${result.errorOutput}" }

        return result.output.lines().last { it.isNotBlank() }
    }

    private companion object {
        const val DRIVER_PACKAGE = "dev.slne.surf.database.libs.org.mariadb.r2dbc"
    }
}

/**
 * Prints the level of the logger named by the first argument.
 */
internal object LoggerLevelProbe {

    @JvmStatic
    fun main(args: Array<String>) {
        println(LogManager.getLogger(args.first()).level)
    }
}
