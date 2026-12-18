package dev.slne.surf.api.minestom.server.impl

/**
 * Flushes the logs of a server whose Log4j configuration disables its own shutdown hook, e.g. with
 * `shutdownHook="disable"` and asynchronous appenders.
 *
 * The surf api addresses pearl and Log4j by reflection and needs no dependency on either.
 */
internal object LogFlush {

    private const val CONSOLE_SHUTDOWN = "io.papermc.pearl.console.log4j.ConsoleShutdown"
    private const val LOG_MANAGER = "org.apache.logging.log4j.LogManager"

    /**
     * Shuts logging down, which drains the asynchronous appenders and closes the appenders. With
     * pearl on the class path, its `ConsoleShutdown` does this and then restores the terminal.
     *
     * Does nothing without Log4j on the class path. A failure is printed to stderr and ignored,
     * since the logging system cannot report it.
     */
    fun flush() {
        try {
            shutdownClass().getMethod("shutdown").invoke(null)
        } catch (_: ClassNotFoundException) {
            // Log4j is not used
        } catch (_: NoClassDefFoundError) {
            // Log4j is only partially on the class path
        } catch (failure: Throwable) {
            System.err.println("Failed to flush the logs")
            (failure.cause ?: failure).printStackTrace()
        }
    }

    private fun shutdownClass(): Class<*> {
        val classLoader = LogFlush::class.java.classLoader

        return try {
            Class.forName(CONSOLE_SHUTDOWN, false, classLoader)
        } catch (_: ClassNotFoundException) {
            Class.forName(LOG_MANAGER, false, classLoader)
        }
    }
}
