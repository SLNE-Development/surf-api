package dev.slne.surf.database.util

import dev.slne.surf.database.reliability.internal.SqlFailure
import io.r2dbc.spi.*

/**
 * Returns whether this failure is a unique or primary key violation: SQLSTATE `23505` on
 * PostgreSQL, error code `1062` on MariaDB.
 *
 * Inspects the first `R2dbcException` in the cause chain that carries a SQLSTATE or vendor code, so
 * it works on the `ExposedR2dbcException` thrown by a statement and on the driver exception alike.
 * Unlike [isDataIntegrityViolation], it does not match foreign key, `NOT NULL` or check constraint
 * violations.
 *
 * On PostgreSQL the failed statement aborts the transaction, so a caller that handles the duplicate
 * must retry in a new transaction. To insert a row only if its key is absent, Exposed's
 * `insertIgnore` keeps the transaction usable.
 */
fun Throwable.isDuplicateKeyViolation(): Boolean {
    return SqlFailure.of(this) == SqlFailure.DUPLICATE_KEY
}

/**
 * Returns whether this failure rolled back its transaction because of a conflict with a concurrent
 * one, so that the whole transaction can be run again: a deadlock (SQLSTATE `40P01`, MariaDB
 * `1213`), a serialization failure (`40001`) or, on MariaDB under REPEATABLE READ with
 * `innodb_snapshot_isolation`, a row changed since the snapshot (`1020`).
 *
 * Inspects the cause chain like [isDuplicateKeyViolation].
 */
fun Throwable.isTransientConflict(): Boolean {
    return SqlFailure.of(this) == SqlFailure.TRANSIENT_CONFLICT
}

/**
 * Returns whether an [R2dbcDataIntegrityViolationException] is in the cause chain: a unique,
 * foreign key, `NOT NULL` or check constraint violation. [isDuplicateKeyViolation] narrows this to
 * unique and primary keys.
 */
fun Throwable.isDataIntegrityViolation(): Boolean {
    return hasCauseOfType<R2dbcDataIntegrityViolationException>()
}

/**
 * Returns whether an [R2dbcBadGrammarException] is in the cause chain, such as invalid SQL or an
 * unknown table or column.
 */
fun Throwable.isBadGrammar(): Boolean = hasCauseOfType<R2dbcBadGrammarException>()

/**
 * Returns whether an [R2dbcPermissionDeniedException] is in the cause chain.
 */
fun Throwable.isPermissionDenied(): Boolean = hasCauseOfType<R2dbcPermissionDeniedException>()

/**
 * Returns whether an [R2dbcRollbackException] is in the cause chain.
 */
fun Throwable.isRollbackException(): Boolean = hasCauseOfType<R2dbcRollbackException>()

/**
 * Returns whether an [R2dbcTimeoutException] is in the cause chain.
 */
fun Throwable.isTimeoutException(): Boolean = hasCauseOfType<R2dbcTimeoutException>()

/**
 * Returns whether an [R2dbcTransientResourceException] is in the cause chain, a failure that a
 * retry may overcome.
 */
fun Throwable.isTransientResourceException(): Boolean {
    return hasCauseOfType<R2dbcTransientResourceException>()
}

/**
 * Returns whether an [R2dbcNonTransientResourceException] is in the cause chain.
 */
fun Throwable.isNonTransientResourceException(): Boolean {
    return hasCauseOfType<R2dbcNonTransientResourceException>()
}

/**
 * Returns this failure followed by each of its causes, outermost first.
 */
internal fun Throwable.causeChain(): Sequence<Throwable> = generateSequence(this) { it.cause }

private inline fun <reified E : Throwable> Throwable.hasCauseOfType(): Boolean {
    return causeChain().any { it is E }
}
