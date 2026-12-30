package dev.slne.surf.microservice.api.command

import net.kyori.adventure.audience.Audience
import org.jetbrains.annotations.ApiStatus

/**
 * Who issued one command line: the console or `microservicectl`.
 *
 * It receives the messages of the command. The console logs them and `microservicectl` writes them
 * to its standard output; failures are logged at warning level or written to standard error.
 * Translatable components are rendered in English: surf-api renders the keys of the command DSL,
 * and Adventure's `GlobalTranslator` renders all others. A microservice adds the translations of
 * its own keys to the `GlobalTranslator`.
 */
@ApiStatus.NonExtendable
public interface MicroserviceCommandSender : Audience {
    /**
     * The channel through which the line arrived.
     */
    public val source: MicroserviceCommandSource

    /**
     * Returns whether the sender has [permission]. The console and `microservicectl` belong to the
     * operator of the service and have every permission.
     */
    public fun hasPermission(permission: String): Boolean {
        return true
    }

    /**
     * Requests a graceful shutdown of the microservice.
     *
     * The shutdown begins once the line has completed and its response was delivered. A call after
     * that has no effect.
     */
    public fun requestShutdown()
}
