package dev.slne.surf.nats.runtime

import dev.slne.surf.nats.InternalNatsApi

/**
 * Connection settings rules of the JVM `NatsConfig` and the JS `connect` options.
 */
@InternalNatsApi
internal object ConnectRules {
    /**
     * Server URL used when no server is configured.
     */
    const val DEFAULT_SERVER = "nats://localhost:4222"
    const val PING_INTERVAL_SECONDS = 10

    /**
     * Reconnect attempts after a lost connection. `-1` reconnects without a limit.
     */
    const val MAX_RECONNECTS = -1

    private const val MASKED_USER_INFO = "***"

    private val userInfoOfUrl = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*://)?[\s\S]*@""")

    private val userInfoInText = Regex("""://\S*@""")

    /**
     * Returns the trimmed, non-empty server URLs of [entries].
     */
    fun servers(entries: Iterable<String>): List<String> {
        return entries
            .map(String::trim)
            .filter(String::isNotEmpty)
    }

    /**
     * Returns the server URLs of a comma-separated list.
     */
    fun parseServers(raw: String): List<String> = servers(raw.split(','))

    /**
     * Returns the server URL [url] with its user-info, such as `user:secret` or a token, replaced
     * by `***`. A URL without user-info is returned unchanged.
     *
     * Works on the raw text, so it also masks a URL that does not parse. The user-info ends at the
     * last `@` of [url].
     */
    fun maskUserInfo(url: String): String {
        return userInfoOfUrl.replace(url) { match -> "${match.groupValues[1]}$MASKED_USER_INFO@" }
    }

    /**
     * Returns [text] with the user-info of every `scheme://user-info@host` URL replaced by `***`.
     *
     * For messages that embed server URLs, such as the failure of the jnats connect.
     */
    fun maskUserInfoInText(text: String): String {
        return userInfoInText.replace(text, "://$MASKED_USER_INFO@")
    }

    /**
     * Returns why the auth settings conflict, or `null`.
     *
     * Username and password must be set together, and at most one of token, username and password,
     * or credentials file may be set. An empty value counts as unset.
     */
    fun authProblem(token: String?, user: String?, pass: String?, credsFile: String?): String? {
        return when {
            user.isNullOrEmpty() != pass.isNullOrEmpty() ->
                "NATS auth: username and password must be set together"

            listOf(token, user, credsFile).count { !it.isNullOrEmpty() } > 1 ->
                "NATS auth: only one of token, username/password or credentials-file may be set"

            else -> null
        }
    }
}
