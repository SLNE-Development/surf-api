package dev.slne.surf.database.util

import io.r2dbc.spi.*
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DatabaseExceptionsTest {

    private val plainFailure = IllegalStateException("no SQL failure")
    private val integrityFailure = R2dbcDataIntegrityViolationException("integrity", "23000", 0)
    private val grammarFailure = R2dbcBadGrammarException("grammar", "42000", 0)

    @Test
    fun duplicateKeyMatchesMariaDbAndPostgreSqlCodes() {
        val mariaDb = R2dbcDataIntegrityViolationException("Duplicate entry", "23000", 1062)
        val postgres = R2dbcDataIntegrityViolationException("duplicate key", "23505", 0)
        val mariaDbOtherClass = R2dbcNonTransientResourceException("Duplicate entry", null, 1062)

        assertDetects(Throwable::isDuplicateKeyViolation, mariaDb)
        assertDetects(Throwable::isDuplicateKeyViolation, postgres)
        assertDetects(Throwable::isDuplicateKeyViolation, mariaDbOtherClass)
    }

    @Test
    fun duplicateKeyIgnoresOtherFailures() {
        val mariaDbForeignKey = R2dbcDataIntegrityViolationException("foreign key", "23000", 1452)
        val postgresForeignKey = R2dbcDataIntegrityViolationException("foreign key", "23503", 0)

        assertIgnores(Throwable::isDuplicateKeyViolation, mariaDbForeignKey)
        assertIgnores(Throwable::isDuplicateKeyViolation, postgresForeignKey)
        assertIgnores(Throwable::isDuplicateKeyViolation, integrityFailure)
        assertIgnores(Throwable::isDuplicateKeyViolation, plainFailure)
    }

    @Test
    fun transientConflictMatchesMariaDbAndPostgreSqlCodes() {
        val mariaDbDeadlock = R2dbcRollbackException("Deadlock found", "40001", 1213)
        val mariaDbDeadlockCodeOnly = R2dbcRollbackException("Deadlock found", null, 1213)
        val mariaDbRecordChanged = R2dbcRollbackException("Record has changed", "HY000", 1020)
        val postgresDeadlock = R2dbcRollbackException("deadlock detected", "40P01", 0)
        val postgresSerialization = R2dbcRollbackException("could not serialize", "40001", 0)

        assertDetects(Throwable::isTransientConflict, mariaDbDeadlock)
        assertDetects(Throwable::isTransientConflict, mariaDbDeadlockCodeOnly)
        assertDetects(Throwable::isTransientConflict, mariaDbRecordChanged)
        assertDetects(Throwable::isTransientConflict, postgresDeadlock)
        assertDetects(Throwable::isTransientConflict, postgresSerialization)
    }

    @Test
    fun transientConflictIgnoresOtherFailures() {
        val mariaDbLockTimeout = R2dbcTimeoutException("Lock wait timeout", "HY000", 1205)
        val postgresLockTimeout = R2dbcTimeoutException("lock not available", "55P03", 0)
        val duplicate = R2dbcDataIntegrityViolationException("duplicate key", "23505", 0)

        assertIgnores(Throwable::isTransientConflict, mariaDbLockTimeout)
        assertIgnores(Throwable::isTransientConflict, postgresLockTimeout)
        assertIgnores(Throwable::isTransientConflict, duplicate)
        assertIgnores(Throwable::isTransientConflict, plainFailure)
    }

    @Test
    fun dataIntegrityViolationMatchesMariaDbAndPostgreSqlFailures() {
        val mariaDb = R2dbcDataIntegrityViolationException("foreign key", "23000", 1452)
        val postgres = R2dbcDataIntegrityViolationException("foreign key", "23503", 0)

        assertDetects(Throwable::isDataIntegrityViolation, mariaDb)
        assertDetects(Throwable::isDataIntegrityViolation, postgres)
        assertIgnores(Throwable::isDataIntegrityViolation, grammarFailure)
        assertIgnores(Throwable::isDataIntegrityViolation, plainFailure)
    }

    @Test
    fun badGrammarMatchesMariaDbAndPostgreSqlFailures() {
        val mariaDb = R2dbcBadGrammarException("syntax error", "42000", 1064)
        val postgres = R2dbcBadGrammarException("syntax error", "42601", 0)

        assertDetects(Throwable::isBadGrammar, mariaDb)
        assertDetects(Throwable::isBadGrammar, postgres)
        assertIgnores(Throwable::isBadGrammar, integrityFailure)
        assertIgnores(Throwable::isBadGrammar, plainFailure)
    }

    @Test
    fun permissionDeniedMatchesMariaDbAndPostgreSqlFailures() {
        val mariaDb = R2dbcPermissionDeniedException("access denied", "28000", 1045)
        val postgres = R2dbcPermissionDeniedException("permission denied", "42501", 0)

        assertDetects(Throwable::isPermissionDenied, mariaDb)
        assertDetects(Throwable::isPermissionDenied, postgres)
        assertIgnores(Throwable::isPermissionDenied, integrityFailure)
        assertIgnores(Throwable::isPermissionDenied, plainFailure)
    }

    @Test
    fun rollbackExceptionMatchesMariaDbAndPostgreSqlFailures() {
        val mariaDb = R2dbcRollbackException("Deadlock found", "40001", 1213)
        val postgres = R2dbcRollbackException("deadlock detected", "40P01", 0)

        assertDetects(Throwable::isRollbackException, mariaDb)
        assertDetects(Throwable::isRollbackException, postgres)
        assertIgnores(Throwable::isRollbackException, integrityFailure)
        assertIgnores(Throwable::isRollbackException, plainFailure)
    }

    @Test
    fun timeoutExceptionMatchesMariaDbAndPostgreSqlFailures() {
        val mariaDb = R2dbcTimeoutException("Lock wait timeout", "HY000", 1205)
        val postgres = R2dbcTimeoutException("canceling statement", "57014", 0)

        assertDetects(Throwable::isTimeoutException, mariaDb)
        assertDetects(Throwable::isTimeoutException, postgres)
        assertIgnores(Throwable::isTimeoutException, integrityFailure)
        assertIgnores(Throwable::isTimeoutException, plainFailure)
    }

    @Test
    fun transientResourceExceptionMatchesMariaDbAndPostgreSqlFailures() {
        val mariaDb = R2dbcTransientResourceException("Too many connections", "08004", 1040)
        val postgres = R2dbcTransientResourceException("too many connections", "53300", 0)

        assertDetects(Throwable::isTransientResourceException, mariaDb)
        assertDetects(Throwable::isTransientResourceException, postgres)
        assertIgnores(Throwable::isTransientResourceException, integrityFailure)
        assertIgnores(Throwable::isTransientResourceException, plainFailure)
    }

    @Test
    fun nonTransientResourceExceptionMatchesMariaDbAndPostgreSqlFailures() {
        val mariaDb = R2dbcNonTransientResourceException("Packet too large", "08S01", 1153)
        val postgres = R2dbcNonTransientResourceException("connection failure", "08006", 0)

        assertDetects(Throwable::isNonTransientResourceException, mariaDb)
        assertDetects(Throwable::isNonTransientResourceException, postgres)
        assertIgnores(Throwable::isNonTransientResourceException, integrityFailure)
        assertIgnores(Throwable::isNonTransientResourceException, plainFailure)
    }

    private fun assertDetects(predicate: (Throwable) -> Boolean, driverFailure: R2dbcException) {
        assertTrue(predicate(driverFailure), "the driver failure itself")
        assertTrue(predicate(wrapTwice(driverFailure)), "the driver failure two causes down")
    }

    private fun assertIgnores(predicate: (Throwable) -> Boolean, failure: Throwable) {
        assertFalse(predicate(failure), "the failure itself")
        assertFalse(predicate(wrapTwice(failure)), "the failure two causes down")
    }

    private fun wrapTwice(failure: Throwable): Throwable {
        return IllegalStateException("outer", RuntimeException("middle", failure))
    }
}
