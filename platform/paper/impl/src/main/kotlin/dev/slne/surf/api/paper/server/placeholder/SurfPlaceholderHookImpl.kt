package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.paper.placeholder.ManualPlaceholderExpansion
import dev.slne.surf.api.paper.placeholder.SurfPlaceholderHook
import dev.slne.surf.api.spring.SurfLifecycle
import org.springframework.stereotype.Service
import java.util.*

/**
 * Holds every registered expansion and attaches it to the installed placeholder plugins while
 * surf-api is enabled.
 *
 * Registrations made before surf-api's `onEnable` are attached there, where a placeholder plugin's
 * rejection is logged and the expansion stays registered; `onDisable` detaches and forgets every
 * registration still held. A holder is detached only if it was attached, so a rejected expansion
 * never removes the one that owns the identifier in the placeholder plugin. A failed detach, a
 * [LinkageError] included, is logged and leaves the other placeholder plugins to be detached.
 * Identifiers are keyed ignoring case, as the placeholder plugins key them. One lock guards the
 * registry and the enabled state.
 */
@Service
class SurfPlaceholderHookImpl internal constructor(
    private val providers: List<PlaceholderProviderHook>,
) : SurfPlaceholderHook, SurfLifecycle {

    private val lock = Any()
    private val registrations = HashMap<String, Registration>()
    private var isEnabled = false

    override fun register(expansion: ManualPlaceholderExpansion) {
        register(expansion.define())
    }

    override fun unregister(expansion: ManualPlaceholderExpansion) {
        unregister(expansion.identifier, owner = expansion)
    }

    /**
     * Registers [definition] and attaches it right away while surf-api is enabled.
     *
     * @param definition the expansion to register
     * @throws IllegalArgumentException if an expansion with the same identifier is registered
     * @throws IllegalStateException if a placeholder plugin rejects the expansion; it is not
     * registered then
     */
    internal fun register(definition: ExpansionDefinition) {
        synchronized(lock) {
            val key = definition.identifier.registryKey()
            require(key !in registrations) {
                "An expansion with identifier '${definition.identifier}' is already registered"
            }

            val connections = providers.map { provider ->
                Connection(provider.pluginName, provider.create(definition))
            }
            val registration = Registration(definition, connections)

            if (isEnabled) {
                attachAll(registration)
            }

            registrations[key] = registration
        }
    }

    /**
     * Unregisters the expansion [identifier] if [owner] declared it.
     *
     * @param identifier the expansion's identifier
     * @param owner the [ExpansionDefinition.owner] the registration must have
     */
    internal fun unregister(identifier: String, owner: Any) {
        synchronized(lock) {
            val key = identifier.registryKey()
            val registration = registrations[key] ?: return
            if (registration.definition.owner !== owner) return

            registrations.remove(key)

            if (isEnabled) {
                detachLoggingFailures(registration)
            }
        }
    }

    override suspend fun onEnable() {
        synchronized(lock) {
            for (registration in registrations.values) {
                attachLoggingFailures(registration)
            }

            isEnabled = true
        }
    }

    override suspend fun onDisable() {
        synchronized(lock) {
            isEnabled = false

            for (registration in registrations.values) {
                detachLoggingFailures(registration)
            }

            registrations.clear()
        }
    }

    private fun attachAll(registration: Registration) {
        var isAttached = false

        try {
            for (connection in registration.connections) {
                connection.attach()
            }

            isAttached = true
        } finally {
            if (!isAttached) {
                detachLoggingFailures(registration)
            }
        }
    }

    private fun attachLoggingFailures(registration: Registration) {
        for (connection in registration.connections) {
            try {
                connection.attach()
            } catch (exception: Exception) {
                log.atSevere()
                    .withCause(exception)
                    .log(
                        "Failed to register the expansion '%s' with %s",
                        registration.definition.identifier,
                        connection.pluginName,
                    )
            }
        }
    }

    private fun detachLoggingFailures(registration: Registration) {
        for (connection in registration.connections) {
            try {
                connection.detach()
            } catch (exception: Exception) {
                logDetachFailure(exception, registration, connection)
            } catch (error: LinkageError) {
                logDetachFailure(error, registration, connection)
            }
        }
    }

    private fun logDetachFailure(
        failure: Throwable,
        registration: Registration,
        connection: Connection,
    ) {
        log.atWarning()
            .withCause(failure)
            .log(
                "Failed to unregister the expansion '%s' from %s",
                registration.definition.identifier,
                connection.pluginName,
            )
    }

    private fun String.registryKey(): String = lowercase(Locale.ROOT)

    private class Registration(
        val definition: ExpansionDefinition,
        val connections: List<Connection>,
    )

    private class Connection(val pluginName: String, private val holder: ExpansionHolder) {
        private var isAttached = false

        fun attach() {
            holder.attach()
            isAttached = true
        }

        fun detach() {
            if (!isAttached) return

            isAttached = false
            holder.detach()
        }
    }

    private companion object {
        val log = logger()
    }
}
