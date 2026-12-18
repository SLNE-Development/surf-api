package dev.slne.surf.api.minestom.server.console;

import dev.slne.surf.api.shared.api.util.InternalSurfApi;
import io.papermc.pearl.console.log4j.ConsoleShutdown;
import java.lang.instrument.Instrumentation;

/**
 * Takes the default shutdown hooks of Log4j and JLine away from a surf Minestom server.
 *
 * <p>Called by the bootstrap agent as a delegate agent, after the libraries are on the system class
 * path and the mixin agent has run, and before {@code main}. The server's own shutdown hook then
 * calls {@code ConsoleShutdown.shutdown()} once the server has stopped, instead of Log4j and JLine
 * shutting down concurrently with it.</p>
 */
@InternalSurfApi
public final class ConsoleShutdownAgent {

    private ConsoleShutdownAgent() {
    }

    /**
     * Disables the default shutdown hooks.
     */
    public static void agentmain(final String args, final Instrumentation instrumentation) {
        ConsoleShutdown.disableDefaultHooks();
    }

    /**
     * Delegates to {@link #agentmain}.
     */
    public static void premain(final String args, final Instrumentation instrumentation) {
        agentmain(args, instrumentation);
    }
}
