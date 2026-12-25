package dev.slne.surf.database.config

import dev.slne.surf.api.config.type.number.IntOr
import dev.slne.surf.database.config.internal.DatabaseConnector
import dev.slne.surf.database.config.internal.PooledConnections
import dev.slne.surf.database.config.internal.newDialect
import dev.slne.surf.database.logger.ComponentSqlLogger
import dev.slne.surf.database.migration.internal.JdbcDataSources
import dev.slne.surf.database.reliability.ReliabilityVendor
import dev.slne.surf.database.testing.TestDatabase
import dev.slne.surf.database.testing.connectionDetails
import kotlinx.coroutines.*
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.slf4j.event.Level
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Checks which connections the pool of [PooledConnections] opens, reuses and closes, against live
 * databases.
 */
@Testcontainers(disabledWithoutDocker = true)
class PooledConnectionsIT {

    @ParameterizedTest
    @EnumSource(ReliabilityVendor::class)
    fun transactionsSucceedAfterTheServerClosedTheIdleConnections(vendor: ReliabilityVendor) {
        val pool = PoolConfig(sizing = PoolConfig.Sizing(initialSize = IntOr.Default(1)))

        withPool(vendor, pool) { connections, testDb ->
            val killed = holdConnections(vendor, testDb, count = 3)
            assertEquals(killed.size, connections.pool.metrics.orElseThrow().idleSize())
            for (id in killed) {
                vendor.kill(testDb, id)
            }
            delay(CLOSE_NOTICE_MILLIS)

            val used = List(killed.size) { connectionId(vendor, testDb) }

            assertTrue(used.none { it in killed }, "killed $killed, used $used")
        }
    }

    @Test
    fun theFirstTransactionOfAnEmptyPoolOpensOneConnection() {
        val vendor = ReliabilityVendor.POSTGRESQL

        withPool(vendor) { connections, testDb ->
            connectionId(vendor, testDb)
            delay(WARMUP_MILLIS)

            assertEquals(1, connections.pool.metrics.orElseThrow().allocatedSize())
        }
    }

    @ParameterizedTest
    @EnumSource(ReliabilityVendor::class)
    fun connectionsWithinIdleTimeAndLifetimeAreReused(vendor: ReliabilityVendor) {
        val generous = listOf(limits(idle = -1, life = -1), limits(idle = 60_000, life = 60_000))

        for (timeouts in generous) {
            assertTrue(isConnectionReused(vendor, timeouts), "not reused with $timeouts")
        }
    }

    @ParameterizedTest
    @EnumSource(ReliabilityVendor::class)
    fun idleTimeAndLifetimeCloseConnections(vendor: ReliabilityVendor) {
        val exceeded = listOf(
            limits(idle = 0, life = -1),
            limits(idle = -1, life = 0),
            limits(idle = SHORT_LIMIT_MILLIS, life = -1),
            limits(idle = -1, life = SHORT_LIMIT_MILLIS),
        )

        for (timeouts in exceeded) {
            assertFalse(isConnectionReused(vendor, timeouts), "reused with $timeouts")
        }
    }

    private fun limits(idle: Long, life: Long): PoolConfig.Timeouts {
        return PoolConfig.Timeouts(maxIdleTimeMillis = idle, maxLifeTimeMillis = life)
    }

    private fun isConnectionReused(
        vendor: ReliabilityVendor,
        timeouts: PoolConfig.Timeouts,
    ): Boolean {
        val sizing = PoolConfig.Sizing(initialSize = IntOr.Default(1))
        val pool = PoolConfig(sizing = sizing, timeouts = timeouts)

        return withPool(vendor, pool) { _, testDb ->
            val first = connectionId(vendor, testDb)
            delay(2 * SHORT_LIMIT_MILLIS)

            first == connectionId(vendor, testDb)
        }
    }

    /**
     * Runs [block] with a pool opened like the application's, and a database on it that runs every
     * transaction once, as the auto-configuration sets it.
     */
    private fun <T> withPool(
        vendor: ReliabilityVendor,
        pool: PoolConfig = PoolConfig(),
        block: suspend (connections: PooledConnections, testDb: TestDatabase) -> T,
    ): T {
        val details = vendor.container().connectionDetails()
        val config = DatabaseConfig(credentials = details, pool = pool)
        val connections = PooledConnections.open(config, "pooled-connections-it")
        val testDb = TestDatabase(
            database = DatabaseConnector.connect(
                connectionFactory = connections.pool,
                dialect = details.databaseType.newDialect(),
                sqlLogger = ComponentSqlLogger(ComponentLogger.logger("PoolIT"), Level.DEBUG),
                customize = { defaultMaxAttempts = 1 },
            ),
            migrationDataSource = JdbcDataSources.create(details),
            releaseResources = connections::close,
        )

        return testDb.use { runBlocking { block(connections, it) } }
    }

    private suspend fun connectionId(vendor: ReliabilityVendor, testDb: TestDatabase): Long {
        return suspendTransaction(db = testDb.database) { with(vendor) { connectionId() } }
    }

    /**
     * Ids of [count] connections that were in use at the same time and are idle on return.
     */
    private suspend fun holdConnections(
        vendor: ReliabilityVendor,
        testDb: TestDatabase,
        count: Int,
    ): List<Long> {
        val allHeld = CompletableDeferred<Unit>()
        val held = AtomicInteger()

        return coroutineScope {
            List(count) {
                async {
                    suspendTransaction(db = testDb.database) {
                        val id = with(vendor) { connectionId() }
                        if (held.incrementAndGet() == count) {
                            allHeld.complete(Unit)
                        }
                        allHeld.await()

                        id
                    }
                }
            }.awaitAll()
        }
    }

    private companion object {
        const val CLOSE_NOTICE_MILLIS = 1_000L
        const val WARMUP_MILLIS = 2_000L
        const val SHORT_LIMIT_MILLIS = 200L
    }
}
