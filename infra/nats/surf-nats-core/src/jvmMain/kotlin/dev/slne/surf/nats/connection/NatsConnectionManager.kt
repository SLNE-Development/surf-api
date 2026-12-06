package dev.slne.surf.nats.connection

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.nats.InternalNatsApi
import dev.slne.surf.nats.config.natsConfig
import dev.slne.surf.nats.runtime.ConnectRules
import dev.slne.surf.nats.runtime.randomId
import io.nats.client.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.jetbrains.annotations.Blocking
import java.io.IOException
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock

/**
 * Holds the single NATS connection of the process that every connected client shares.
 *
 * Clients open and close it only through [SharedNatsConnection], which opens it with the first
 * share and closes it with the last, so a client that no context connected never keeps it open. The
 * connection reconnects without limit. [connect] and [disconnect] are idempotent and serialized
 * on this object.
 */
@InternalNatsApi
internal object NatsConnectionManager {

    private val log = logger()

    /**
     * Random identifier of this process, part of the `Surf-Origin` header and of the default
     * connection name.
     */
    val instanceId: String = randomId()

    @Volatile
    private var connection: Connection? = null

    private val flushLock = ReentrantLock(true)

    /**
     * Connects with the settings of `natsConfig` unless a connection exists.
     *
     * Blocks until connected. The first call loads and validates the configuration. Throws when the
     * configuration is invalid or no server is reachable.
     */
    @Blocking
    fun connect() {
        if (connection != null) return

        synchronized(this) {
            if (connection != null) return

            val options = Options.builder()
                .servers(natsConfig.servers.toTypedArray())
                .connectionName(natsConfig.connectionName ?: "surf-nats-$instanceId")
                .reconnectWait(Duration.ofMillis(natsConfig.reconnectWait.toLong()))
                .maxReconnects(ConnectRules.MAX_RECONNECTS)
                .reportNoResponders()
                .dontForceFlushOnRequest()
                .pingInterval(Duration.ofSeconds(ConnectRules.PING_INTERVAL_SECONDS.toLong()))
                .advancedRequestBehavior()
                .connectionListener(NatsConnectionLogger())
                .errorListener(
                    object : ErrorListener {
                        override fun errorOccurred(conn: Connection, error: String) {
                            log.atWarning()
                                .log("NATS error: %s", error)
                        }

                        override fun exceptionOccurred(conn: Connection, exp: Exception) {
                            val ioException = exp as? IOException ?: exp.cause as? IOException

                            if (ioException != null) {
                                log.atWarning()
                                    .withCause(ioException)
                                    .log("NATS I/O error: %s", ioException.message)
                            } else {
                                log.atWarning()
                                    .withCause(exp)
                                    .log("NATS exception")
                            }
                        }

                        override fun slowConsumerDetected(conn: Connection, consumer: Consumer) {
                            log.atWarning()
                                .log("NATS slow consumer: %s", consumer)
                        }
                    },
                )
                .apply {
                    val auth = natsConfig.auth

                    when {
                        auth.token != null -> token(auth.token.toCharArray())
                        auth.username != null -> userInfo(auth.username, auth.password!!)
                        auth.credentialsFile != null -> credentialPath(
                            auth.credentialsFile.toString(),
                        )
                    }
                }
                .build()

            this.connection = open(options)
        }
    }

    /**
     * Connects with [options]. A failure message that lists server URLs shows them without their
     * user-info.
     */
    @Blocking
    fun open(options: Options): Connection {
        try {
            return Nats.connect(options)
        } catch (e: IOException) {
            throw e.withMaskedUserInfo()
        }
    }

    /**
     * Returns this exception with the user-info of the server URLs in its message masked.
     *
     * A masked copy does not chain this exception, whose message repeats the unmasked URLs.
     */
    private fun IOException.withMaskedUserInfo(): IOException {
        val original = message ?: return this
        val masked = ConnectRules.maskUserInfoInText(original)
        if (masked == original) return this

        return IOException(masked).also { copy -> copy.stackTrace = stackTrace }
    }

    /**
     * Drains the connection within the configured drain timeout and closes it when the drain fails
     * or times out.
     */
    @Blocking
    fun disconnect() {
        synchronized(this) {
            val connection = connection ?: return

            this.connection = null

            val timeout = Duration.ofSeconds(natsConfig.drainTimeout.toLong())

            log.atInfo()
                .log("Disconnecting from NATS (drain timeout %ds)", timeout.toSeconds())

            try {
                if (!connection.drain(timeout).get()) {
                    connection.close()
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                connection.close()
            } catch (e: Exception) {
                log.atWarning()
                    .withCause(e)
                    .log("Failed to disconnect from NATS, still closing connection...")
                connection.close()
            }
        }
    }

    /**
     * Returns the connection. Throws [IllegalStateException] before [connect] and after
     * [disconnect].
     */
    fun connection(): Connection = checkNotNull(connection) { "NATS is not connected" }

    /**
     * Flushes the shared connection and fails with a [TimeoutException] after [timeout], including
     * the wait for the flush lock.
     */
    suspend fun flush(timeout: Duration) {
        runInterruptible(Dispatchers.IO) {
            withFlushLock(timeout) { remaining -> connection().flush(remaining) }
        }
    }

    /**
     * Runs [block] under the flush lock of the shared connection and passes it the part of
     * [timeout] that is left.
     *
     * Every operation that pings the server and waits for the pong, such as `Connection.flush` or
     * `Dispatcher.drain`, must run under this lock: jnats drops the connection of all clients when
     * more pings than `maxPingsOut` are outstanding. The lock is fair. Throws a [TimeoutException]
     * when the lock is not acquired within [timeout].
     */
    @Blocking
    fun <T> withFlushLock(timeout: Duration, block: (remaining: Duration) -> T): T {
        val deadline = System.nanoTime() + timeout.toNanos()

        if (!flushLock.tryLock(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
            throw TimeoutException("Timed out after $timeout waiting for the NATS flush lock")
        }

        try {
            val remaining = deadline - System.nanoTime()
            // jnats treats a zero timeout as no timeout
            if (remaining <= 0) throw TimeoutException(
                "No time left of $timeout after acquiring the NATS flush lock",
            )

            return block(Duration.ofNanos(remaining))
        } finally {
            flushLock.unlock()
        }
    }

    /**
     * Returns the current connection state, or `null` before [connect] and after [disconnect].
     */
    fun health(): NatsConnectionHealth? {
        val connection = connection ?: return null

        val status = connection.status

        return NatsConnectionHealth(
            connectionName = connection.options.connectionName,
            connected = status == Connection.Status.CONNECTED,
            status = status.name,
        )
    }
}