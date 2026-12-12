package dev.slne.surf.database.transaction

import dev.slne.surf.database.testing.DatabaseContainers
import dev.slne.surf.database.testing.connectionDetails
import dev.slne.surf.database.testing.toTestDatabase
import io.r2dbc.spi.IsolationLevel
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.r2dbc.R2dbcTransaction
import org.junit.jupiter.api.Test
import org.testcontainers.junit.jupiter.Testcontainers
import kotlin.test.assertEquals

/**
 * [retryingTransaction] runs at the isolation level the database is configured with unless the call
 * names one. Only PostgreSQL reports the level of the running transaction.
 */
@Testcontainers(disabledWithoutDocker = true)
class RetryingTransactionIsolationIT {

    @Test
    fun `no isolation argument uses the configured default`() = runBlocking {
        val details = DatabaseContainers.postgres().connectionDetails(fresh = true)
        val testDb = details.toTestDatabase(
            customize = { defaultR2dbcIsolationLevel = IsolationLevel.REPEATABLE_READ },
        )

        try {
            val level = testDb.database.retryingTransaction { isolationLevel() }

            assertEquals("repeatable read", level)
        } finally {
            testDb.close()
        }
    }

    @Test
    fun `an isolation argument overrides the configured default`() = runBlocking {
        val details = DatabaseContainers.postgres().connectionDetails(fresh = true)
        val testDb = details.toTestDatabase(
            customize = { defaultR2dbcIsolationLevel = IsolationLevel.REPEATABLE_READ },
        )

        try {
            val level = testDb.database.retryingTransaction(IsolationLevel.SERIALIZABLE) {
                isolationLevel()
            }

            assertEquals("serializable", level)
        } finally {
            testDb.close()
        }
    }

    private suspend fun R2dbcTransaction.isolationLevel(): String? {
        val levels = checkNotNull(
            exec("SELECT current_setting('transaction_isolation')") {
                it.get(0, String::class.java)
            },
        )

        return levels.single()
    }
}
