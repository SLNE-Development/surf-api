package dev.slne.surf.nats.config

import dev.slne.surf.api.config.ConfigHandles
import dev.slne.surf.api.config.constraints.ExistingFile
import dev.slne.surf.api.config.type.number.IntOr
import dev.slne.surf.nats.InternalNatsApi
import dev.slne.surf.nats.NatsHandlerLimits
import dev.slne.surf.nats.protocol.ProtocolDefaults
import dev.slne.surf.nats.runtime.ConnectRules
import dev.slne.surf.nats.runtime.RuntimeDefaults
import io.nats.client.Options
import io.nats.client.support.NatsUri
import org.spongepowered.configurate.objectmapping.ConfigSerializable
import java.net.URISyntaxException
import java.nio.file.Path

/**
 * Settings of the shared NATS connection, read from `config.yml` in the directory of
 * [NatsConfigLocation].
 *
 * Keys are the kebab-case property names, such as `drain-timeout-seconds`. Unset numeric values
 * fall back to the jnats reconnect wait, a drain timeout of 10 seconds, the handler limits of
 * [NatsHandlerLimits] and an offloaded payload limit of
 * [ProtocolDefaults.MAX_OFFLOADED_PAYLOAD_BYTES]. The `*-by-service` maps are keyed by the proto
 * full name of the service.
 *
 * [replySubjectPrefixes] restricts the subjects a persistent service publishes its replies to, see
 * [allowsReplySubject].
 */
@InternalNatsApi
@ConfigSerializable
internal data class NatsConfig(
    val servers: List<String> = listOf(ConnectRules.DEFAULT_SERVER),
    val auth: Auth = Auth(),
    val connectionName: String? = null,
    val reconnectWaitMillis: IntOr.Default = IntOr.Default.USE_DEFAULT,
    val drainTimeoutSeconds: IntOr.Default = IntOr.Default.USE_DEFAULT,
    val maxConcurrentHandlers: IntOr.Default = IntOr.Default.USE_DEFAULT,
    val maxConcurrentHandlersByService: Map<String, Int> = emptyMap(),
    val maxConcurrentLongHandlers: IntOr.Default = IntOr.Default.USE_DEFAULT,
    val maxConcurrentLongHandlersByService: Map<String, Int> = emptyMap(),
    val maxOffloadedPayloadBytes: IntOr.Default = IntOr.Default.USE_DEFAULT,
    val replySubjectPrefixes: List<String> = listOf(DEFAULT_REPLY_SUBJECT_PREFIX),
) {

    val reconnectWait = reconnectWaitMillis or Options.DEFAULT_RECONNECT_WAIT.toMillis().toInt()
    val drainTimeout = drainTimeoutSeconds or RuntimeDefaults.DRAIN_TIMEOUT_SECONDS
    val maxOffloadedPayload = maxOffloadedPayloadBytes or ProtocolDefaults.MAX_OFFLOADED_PAYLOAD_BYTES

    /**
     * Returns how many handlers of the service with the proto name [serviceName] may run at the
     * same time.
     *
     * The entries of this configuration for [serviceName] take precedence over its global values,
     * and both over [defaults]. A configured total without a configured long share gets half of
     * that total as its long share.
     */
    fun handlerLimits(
        serviceName: String,
        defaults: HandlerLimits = NatsHandlerLimits.defaults,
    ): HandlerLimits {
        return defaults.overriddenBy(
            total = maxConcurrentHandlersByService[serviceName] ?: maxConcurrentHandlers.value,
            long = maxConcurrentLongHandlersByService[serviceName]
                ?: maxConcurrentLongHandlers.value,
        )
    }

    /**
     * Returns whether a persistent service may publish a reply to [replySubject], that is, whether
     * it starts with one of the [replySubjectPrefixes].
     */
    fun allowsReplySubject(replySubject: String): Boolean {
        return replySubjectPrefixes.any { prefix -> replySubject.startsWith(prefix) }
    }

    /**
     * Authentication settings. At most one of [token], [username] with [password], or
     * [credentialsFile] may be set.
     */
    @ConfigSerializable
    data class Auth(
        val token: String? = null,
        val username: String? = null,
        val password: String? = null,
        @ExistingFile val credentialsFile: Path? = null,
    ) {
        fun validate() {
            ConnectRules.authProblem(
                token,
                username,
                password,
                credentialsFile?.toString(),
            )?.let(::error)
        }

        /**
         * Returns these settings with empty values unset, as [ConnectRules.authProblem] treats
         * them.
         */
        fun withoutEmptyValues(): Auth {
            return Auth(
                token = token?.takeUnless(String::isEmpty),
                username = username?.takeUnless(String::isEmpty),
                password = password?.takeUnless(String::isEmpty),
                credentialsFile = credentialsFile?.takeUnless { it.toString().isEmpty() },
            )
        }

        companion object {
            /**
             * Returns the auth settings of the `SURF_NATS_*` environment variables, or `null` when
             * none is set.
             */
            fun fromEnv(): Auth? {
                val auth = Auth(
                    token = NatsEnvironment.SURF_NATS_TOKEN,
                    username = NatsEnvironment.SURF_NATS_USERNAME,
                    password = NatsEnvironment.SURF_NATS_PASSWORD,
                    credentialsFile = NatsEnvironment.SURF_NATS_CREDENTIALS_FILE,
                ).withoutEmptyValues()

                return auth.takeIf { it != Auth() }
            }
        }
    }

    fun validate() {
        check(servers.isNotEmpty()) { "NATS servers must not be empty" }
        check(drainTimeout > 0) { "NATS drain-timeout-seconds must be positive, was $drainTimeout" }
        check(reconnectWait >= 0) {
            "NATS reconnect-wait-millis must not be negative, was $reconnectWait"
        }
        check(maxOffloadedPayload > 0) {
            "NATS max-offloaded-payload-bytes must be positive, was $maxOffloadedPayload"
        }
        validateHandlerLimits()

        for (prefix in replySubjectPrefixes) {
            check(prefix.isNotBlank()) {
                "NATS reply-subject-prefixes must not contain a blank prefix"
            }
        }

        for (rawServer in servers) {
            try {
                NatsUri(rawServer)
            } catch (e: URISyntaxException) {
                val server = ConnectRules.maskUserInfo(rawServer)
                throw IllegalStateException("Invalid NATS server URI: $server (${e.reason})")
            }
        }

        auth.validate()
    }

    private fun validateHandlerLimits() {
        maxConcurrentHandlers.value?.let { limit ->
            check(limit > 0) { "NATS max-concurrent-handlers must be positive, was $limit" }
        }
        maxConcurrentLongHandlers.value?.let { limit ->
            check(limit > 0) { "NATS max-concurrent-long-handlers must be positive, was $limit" }
            val total = maxConcurrentHandlers.value ?: return@let
            check(limit <= total) {
                "NATS max-concurrent-long-handlers must not exceed max-concurrent-handlers ($total), was $limit"
            }
        }

        for ((service, limit) in maxConcurrentHandlersByService) {
            check(limit > 0) {
                "NATS max-concurrent-handlers-by-service of $service must be positive, was $limit"
            }
        }

        for ((service, limit) in maxConcurrentLongHandlersByService) {
            check(limit > 0) {
                "NATS max-concurrent-long-handlers-by-service of $service must be positive, was $limit"
            }
            val total = maxConcurrentHandlersByService[service] ?: continue
            check(limit <= total) {
                "NATS max-concurrent-long-handlers-by-service of $service must not exceed its " +
                    "max-concurrent-handlers-by-service ($total), was $limit"
            }
        }
    }

    /**
     * Returns this configuration with each set `SURF_NATS_*` environment variable in place of its
     * key.
     *
     * Any auth variable replaces the whole [auth] block. The per-service handler limits have no
     * variables.
     */
    fun overwriteFromEnv(): NatsConfig {
        return copy(
            servers = NatsEnvironment.SURF_NATS_SERVERS ?: servers,
            connectionName = NatsEnvironment.SURF_NATS_CONNECTION_NAME ?: connectionName,
            maxConcurrentHandlers = NatsEnvironment.SURF_NATS_MAX_CONCURRENT_HANDLERS?.let(
                IntOr::Default,
            )
                ?: maxConcurrentHandlers,
            maxConcurrentLongHandlers = NatsEnvironment.SURF_NATS_MAX_CONCURRENT_LONG_HANDLERS?.let(
                IntOr::Default,
            )
                ?: maxConcurrentLongHandlers,
            auth = (Auth.fromEnv() ?: auth).withoutEmptyValues(),
        )
    }

    companion object {

        /**
         * Reads `config.yml` in the directory of [NatsConfigLocation], writing it with its
         * defaults if it is missing, and applies the environment overrides.
         *
         * @return the validated settings
         * @throws IllegalStateException if a setting is invalid after the overrides
         */
        fun load(): NatsConfig {
            val file = NatsConfigLocation.resolve().resolve(FILE_NAME)
            val loaded = ConfigHandles.open<NatsConfig>(file).use { handle -> handle.value }

            return loaded.overwriteFromEnv()
                .also { config -> config.validate() }
        }

        const val DEFAULT_REPLY_SUBJECT_PREFIX = "_INBOX."

        private const val FILE_NAME = "config.yml"
    }
}

@InternalNatsApi
internal val natsConfig by lazy { NatsConfig.load() }
