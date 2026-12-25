package dev.slne.surf.database.config.internal

import dev.slne.surf.database.config.DatabaseConfig
import io.r2dbc.pool.ConnectionPool
import io.r2dbc.pool.ConnectionPoolConfiguration
import io.r2dbc.spi.Connection
import io.r2dbc.spi.ValidationDepth
import reactor.core.publisher.Mono
import reactor.netty.resources.LoopResources
import reactor.pool.PooledRefMetadata
import java.time.Duration
import java.time.Duration.ofMillis
import java.util.function.BiPredicate

/**
 * An r2dbc-pool [ConnectionPool] with an event loop of its own, built from a [DatabaseConfig].
 *
 * The pool hands out no idle connection that exceeded its idle time or lifetime or that its driver
 * reports as closed, for example after a database restart; it takes the next one instead.
 *
 * [close] disposes the pool, then the event loop.
 */
internal class PooledConnections private constructor(
    val pool: ConnectionPool,
    private val loopResources: LoopResources,
) : AutoCloseable {

    override fun close() {
        try {
            pool.dispose()
        } finally {
            loopResources.dispose()
        }
    }

    companion object {

        /**
         * Builds the pool for [config]; [name] names the pool and its event loop threads.
         */
        fun open(config: DatabaseConfig, name: String): PooledConnections {
            val details = config.credentials
            val timeouts = config.pool.timeouts
            val sizing = config.pool.sizing
            val loopResources = LoopResources.create(
                "${details.databaseType.vendor}-r2dbc-event-loop-$name",
                1,
                4,
                true,
            )

            val connectionFactory = R2dbcConnectionFactories.create(
                details,
                ofMillis(timeouts.lockTimeoutMillis),
                loopResources,
            )
            val maxIdleTime = ofMillis(timeouts.maxIdleTimeMillis)
            val maxLifeTime = ofMillis(timeouts.maxLifeTimeMillis)
            val isEvictable = evictionPredicate(
                maxIdleTime = maxIdleTime,
                maxLifeTime = maxLifeTime,
            )
            val poolConfiguration = ConnectionPoolConfiguration.builder()
                .connectionFactory(connectionFactory)
                // A retry would restart the acquire timeout at the end of the queue
                .acquireRetry(0)
                .initialSize(sizing.resolvedInitialSize)
                .minIdle(sizing.minIdle)
                .maxSize(sizing.maxSize)
                .maxAcquireTime(ofMillis(timeouts.maxAcquireTimeMillis))
                .maxCreateConnectionTime(ofMillis(timeouts.maxCreateConnectionTimeMillis))
                .maxIdleTime(maxIdleTime)
                .maxLifeTime(maxLifeTime)
                .maxValidationTime(ofMillis(timeouts.maxValidationTimeMillis))
                .name(name)
                .customizer { pool -> pool.evictionPredicate(isEvictable) }
                .build()

            return PooledConnections(ConnectionPool(poolConfiguration), loopResources)
        }

        /**
         * Builds the predicate that replaces r2dbc-pool's eviction rule. It repeats the idle time
         * and lifetime limits of that rule: a zero duration evicts every connection, and a negative
         * duration turns the limit off. It also evicts a connection that its driver reports as
         * closed.
         *
         * The pool calls the predicate before it hands out an idle connection, on release and in
         * the background, partly on event loop threads, so it must not block.
         */
        private fun evictionPredicate(
            maxIdleTime: Duration,
            maxLifeTime: Duration,
        ): BiPredicate<Connection, PooledRefMetadata> {
            val evictsImmediately = maxIdleTime.isZero || maxLifeTime.isZero

            return BiPredicate { connection, metadata ->
                evictsImmediately ||
                    maxIdleTime.isReachedBy(metadata.idleTime()) ||
                    maxLifeTime.isReachedBy(metadata.lifeTime()) ||
                    connection.isKnownClosed()
            }
        }

        private fun Duration.isReachedBy(millis: Long): Boolean {
            return !isNegative && millis >= toMillis()
        }

        /**
         * Whether the driver knows the connection to be closed. Both drivers answer
         * [ValidationDepth.LOCAL] on subscription, without network I/O.
         */
        private fun Connection.isKnownClosed(): Boolean {
            val validation = Mono.from(validate(ValidationDepth.LOCAL)).toFuture()

            return validation.getNow(false) != true
        }
    }
}
