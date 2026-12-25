package dev.slne.surf.database.config

import dev.slne.surf.api.config.type.number.IntOr
import org.spongepowered.configurate.objectmapping.ConfigSerializable
import org.spongepowered.configurate.objectmapping.meta.Comment
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Sizing and timeouts of the connection pool.
 */
@ConfigSerializable
data class PoolConfig(
    val sizing: Sizing = Sizing(),
    val timeouts: Timeouts = Timeouts(),
) {

    /**
     * The size limits of the pool.
     *
     * @property initialSize the number of connections the pool refills to on demand: a transaction
     * that finds no idle connection while fewer are open makes the pool open all missing ones, one
     * after the other. The pool does not keep them open
     * @property minIdle raises that number if it is larger than [initialSize]
     */
    @ConfigSerializable
    data class Sizing(
        @param:Comment("The number of connections to open in a row when none is idle. Defaults to 1.")
        val initialSize: IntOr.Default = IntOr.Default.USE_DEFAULT,
        val minIdle: Int = 0,
        val maxSize: Int = 10,
    ) {
        val resolvedInitialSize: Int = initialSize or DEFAULT_INITIAL_SIZE

        private companion object {
            const val DEFAULT_INITIAL_SIZE = 1
        }
    }

    /**
     * Timeouts of the pool and of its connections, in milliseconds.
     *
     * @property lockTimeoutMillis how long a statement waits for a row lock before it fails, in
     * `1..Int.MAX_VALUE` (the range of PostgreSQL's `lock_timeout`); MariaDB rounds it up to whole
     * seconds
     */
    @ConfigSerializable
    data class Timeouts(
        val maxAcquireTimeMillis: Long = 5.seconds.inWholeMilliseconds,
        val maxCreateConnectionTimeMillis: Long = 5.seconds.inWholeMilliseconds,
        val maxValidationTimeMillis: Long = -1,
        val maxIdleTimeMillis: Long = 60.seconds.inWholeMilliseconds,
        val maxLifeTimeMillis: Long = 30.minutes.inWholeMilliseconds,
        @param:Comment(
            "How long a statement waits for a row lock before it fails. MariaDB rounds it up to whole seconds.",
        )
        val lockTimeoutMillis: Long = 10.seconds.inWholeMilliseconds,
    )
}