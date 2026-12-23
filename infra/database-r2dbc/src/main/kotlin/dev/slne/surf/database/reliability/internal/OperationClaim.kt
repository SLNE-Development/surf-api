package dev.slne.surf.database.reliability.internal

import dev.slne.surf.database.config.DatabaseType
import dev.slne.surf.database.reliability.operation.AtomicOperationInProgressException
import dev.slne.surf.database.reliability.operation.OperationKey
import dev.slne.surf.database.util.isDuplicateKeyViolation
import io.r2dbc.spi.R2dbcException
import kotlinx.coroutines.flow.single
import org.jetbrains.exposed.v1.core.IColumnType
import org.jetbrains.exposed.v1.core.TextColumnType
import org.jetbrains.exposed.v1.core.VarCharColumnType
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.r2dbc.R2dbcTransaction
import java.time.Instant
import kotlin.time.Duration

/**
 * Statements on the row of an operation key that wait at most [lockTimeout] for a concurrent
 * execution of the same key.
 *
 * The wait is bounded per statement: `SET STATEMENT … FOR` on MariaDB; on PostgreSQL a
 * transaction-local `lock_timeout` set before the statement. [insert] restores the previous value
 * in its `RETURNING` clause, so statements of the operation itself keep the lock timeout that was
 * in effect before the claim. On both vendors, a wait longer than [lockTimeout] fails with
 * [AtomicOperationInProgressException].
 *
 * PostgreSQL takes one statement to set the bound and one for the insert. The order inside both is
 * part of the contract: a materialized CTE reads the previous value before the bound replaces it,
 * and `RETURNING` is evaluated after the insert has waited for a concurrent claim of the key.
 *
 * Every exception of a claim statement requires the caller to roll back the whole transaction.
 * PostgreSQL aborts the transaction on any error, so the previous lock timeout is only restored by
 * a successful [insert]; MariaDB rolls back only the failed statement, and committing the rest
 * would persist work without a claim.
 */
internal class OperationClaim(
    private val databaseType: DatabaseType,
    private val lockTimeout: Duration,
) {

    /**
     * Inserts the claim row of [key].
     *
     * @throws ClaimTakenException if a committed row with the same key exists; the transaction must
     * be abandoned
     * @throws AtomicOperationInProgressException if the key stayed locked for [lockTimeout]
     */
    suspend fun insert(
        transaction: R2dbcTransaction,
        key: OperationKey,
        fingerprint: ByteArray,
        now: Instant,
        expiresAt: Instant,
    ) {
        val arguments = key.arguments() + listOf(
            ByteArrayColumnType() to fingerprint,
            UtcInstantColumnType() to now,
            UtcInstantColumnType() to expiresAt,
        )

        try {
            execBounded(
                transaction = transaction,
                key = key,
                sql = INSERT,
                statementType = StatementType.INSERT,
                arguments = arguments,
                restoresLockTimeout = true,
            )
        } catch (e: R2dbcException) {
            if (e.isDuplicateKeyViolation()) throw ClaimTakenException()

            throw e
        }
    }

    /**
     * Deletes the row of [key] if it expired at [now].
     *
     * Must be the last statement of [transaction]: on PostgreSQL the bounded lock timeout stays in
     * effect until the transaction ends.
     *
     * @throws AtomicOperationInProgressException if the key stayed locked for [lockTimeout]
     */
    suspend fun deleteIfExpired(transaction: R2dbcTransaction, key: OperationKey, now: Instant) {
        execBounded(
            transaction = transaction,
            key = key,
            sql = DELETE_EXPIRED,
            statementType = StatementType.DELETE,
            arguments = key.arguments() + (UtcInstantColumnType() to now),
            restoresLockTimeout = false,
        )
    }

    /**
     * Executes [sql] with a lock wait of at most [lockTimeout].
     *
     * @param restoresLockTimeout Whether to append a `RETURNING` clause to [sql] that restores the
     * previous PostgreSQL lock timeout; [sql] must then insert exactly one row and have no
     * `RETURNING` clause of its own.
     */
    private suspend fun execBounded(
        transaction: R2dbcTransaction,
        key: OperationKey,
        sql: String,
        statementType: StatementType,
        arguments: List<Pair<IColumnType<*>, Any?>>,
        restoresLockTimeout: Boolean,
    ) {
        try {
            when (databaseType) {
                DatabaseType.MARIADB -> {
                    transaction.exec(
                        stmt =
                            "SET STATEMENT innodb_lock_wait_timeout = ${mariaDbSeconds()} FOR $sql",
                        args = arguments,
                        explicitStatementType = statementType,
                    )
                }

                DatabaseType.POSTGRESQL -> {
                    val previousLockTimeout = transaction.replaceLockTimeout()

                    if (restoresLockTimeout) {
                        transaction.exec(
                            stmt = "$sql $RETURNING_LOCK_TIMEOUT",
                            args = arguments + (TextColumnType() to previousLockTimeout),
                            explicitStatementType = statementType,
                        )
                    } else {
                        transaction.exec(
                            stmt = sql,
                            args = arguments,
                            explicitStatementType = statementType,
                        )
                    }
                }
            }
        } catch (e: R2dbcException) {
            if (SqlFailure.of(e) == SqlFailure.LOCK_TIMEOUT) {
                throw AtomicOperationInProgressException(key, e)
            }

            throw e
        }
    }

    /**
     * Sets the transaction-local `lock_timeout` to [lockTimeout] and returns the previous value.
     */
    private suspend fun R2dbcTransaction.replaceLockTimeout(): String {
        val previous = exec(
            stmt = REPLACE_LOCK_TIMEOUT,
            args = listOf(TextColumnType() to "${lockTimeout.inWholeMilliseconds}ms"),
            explicitStatementType = StatementType.SELECT,
            transform = { row -> row.get(0, String::class.java) },
        )

        return checkNotNull(previous).single() ?: error("PostgreSQL returned no lock_timeout")
    }

    private fun OperationKey.arguments(): List<Pair<IColumnType<*>, Any?>> {
        return listOf(
            VarCharColumnType() to owner,
            VarCharColumnType() to operation,
            VarCharColumnType() to idempotencyKey,
        )
    }

    /**
     * [lockTimeout] rounded up to the whole seconds of `innodb_lock_wait_timeout`.
     *
     * [AtomicOperationsConfig][dev.slne.surf.database.reliability.operation.AtomicOperationsConfig]
     * bounds [lockTimeout] to 1 ms .. [Int.MAX_VALUE] ms, so the result is 1 to 2,147,484 seconds:
     * never `0`, which would not wait at all, and within MariaDB's limit of 100,000,000 seconds.
     */
    private fun mariaDbSeconds(): Long {
        return Math.ceilDiv(lockTimeout.inWholeMilliseconds, MILLIS_PER_SECOND)
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1000L
        const val INSERT = "INSERT INTO surf_atomic_operations " +
            "(owner, operation, idempotency_key, request_fingerprint, created_at, expires_at) " +
            "VALUES (?, ?, ?, ?, ?, ?)"
        const val REPLACE_LOCK_TIMEOUT = "WITH previous AS MATERIALIZED " +
            "(SELECT current_setting('lock_timeout') AS value) " +
            "SELECT value, set_config('lock_timeout', ?, true) FROM previous"
        const val RETURNING_LOCK_TIMEOUT = "RETURNING set_config('lock_timeout', ?, true)"
        const val DELETE_EXPIRED = "DELETE FROM surf_atomic_operations " +
            "WHERE owner = ? AND operation = ? AND idempotency_key = ? AND expires_at <= ?"
    }
}
