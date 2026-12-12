package dev.slne.surf.database.table

import dev.slne.surf.database.columns.time.CurrentOffsetDateTime
import dev.slne.surf.database.columns.time.CurrentZonedDateTime
import dev.slne.surf.database.columns.time.zonedDateTime
import dev.slne.surf.database.testing.DatabaseContainers
import dev.slne.surf.database.testing.TestDatabase
import dev.slne.surf.database.testing.toTestDatabase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.SchemaUtils
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.testcontainers.containers.JdbcDatabaseContainer
import org.testcontainers.junit.jupiter.Testcontainers
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The DDL that [AuditableTable] and [AuditableULongIdTable] emit keeps `updated_at` current, and
 * the current-timestamp expressions render without an update clause.
 */
@Testcontainers(disabledWithoutDocker = true)
class AuditableTablesIT {

    enum class Vendor(val container: () -> JdbcDatabaseContainer<*>) {
        POSTGRESQL(DatabaseContainers::postgres),
        MARIADB(DatabaseContainers::mariadb),
    }

    private class Events : AuditableTable("audit_events") {
        val id = integer("id")
        val note = varchar("note", 16)
        val seenAt = zonedDateTime("seen_at").defaultExpression(CurrentZonedDateTime)

        override val primaryKey = PrimaryKey(id)
    }

    private class Bans : AuditableULongIdTable("audit_bans") {
        val note = varchar("note", 16)
    }

    @ParameterizedTest
    @EnumSource(Vendor::class)
    fun currentTimestampExpressionsHaveNoUpdateClause(vendor: Vendor) = withDatabase(vendor) { db ->
        val expected = when (vendor) {
            Vendor.POSTGRESQL -> "(CURRENT_TIMESTAMP AT TIME ZONE 'UTC')"
            Vendor.MARIADB -> "CURRENT_TIMESTAMP(6)"
        }

        suspendTransaction(db.database) {
            assertEquals(expected, CurrentOffsetDateTime.toString())
            assertEquals(expected, CurrentZonedDateTime.toString())
        }
    }

    @ParameterizedTest
    @EnumSource(Vendor::class)
    fun createStatementKeepsOnlyUpdatedAtCurrent(vendor: Vendor) = withDatabase(vendor) { db ->
        val statements = suspendTransaction(db.database) {
            Events().createStatement() + Bans().createStatement()
        }
        val ddl = statements.joinToString("\n")

        when (vendor) {
            Vendor.MARIADB -> {
                assertContains(ddl, "created_at TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL")
                assertContains(
                    ddl,
                    "updated_at TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6) " +
                        "ON UPDATE CURRENT_TIMESTAMP(6) NOT NULL",
                )
                assertContains(ddl, "seen_at TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL")
                assertFalse(ddl.contains("TRIGGER"), ddl)
            }

            Vendor.POSTGRESQL -> {
                assertFalse(ddl.contains("ON UPDATE"), ddl)
                assertContains(ddl, "CREATE TRIGGER audit_events_set_updated_at BEFORE UPDATE")
                assertContains(ddl, "CREATE TRIGGER audit_bans_set_updated_at BEFORE UPDATE")
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Vendor::class)
    fun updatedAtAdvancesOnUpdate(vendor: Vendor) = withDatabase(vendor) { db ->
        val events = Events()
        val bans = Bans()

        suspendTransaction(db.database) {
            SchemaUtils.create(events, bans)
            events.insert {
                it[id] = 1
                it[note] = "inserted"
            }
            bans.insert { it[note] = "inserted" }
        }

        val eventsBefore = suspendTransaction(db.database) { events.selectAll().single() }
        val bansBefore = suspendTransaction(db.database) { bans.selectAll().single() }

        delay(SETTLE_MILLIS)

        suspendTransaction(db.database) {
            events.update({ events.id eq 1 }) { it[note] = "updated" }
            bans.update({ bans.id eq bansBefore[bans.id] }) { it[note] = "updated" }
        }

        val eventsAfter = suspendTransaction(db.database) { events.selectAll().single() }
        val bansAfter = suspendTransaction(db.database) { bans.selectAll().single() }

        assertTrue(eventsAfter[events.updatedAt] > eventsBefore[events.updatedAt])
        assertEquals(eventsBefore[events.createdAt], eventsAfter[events.createdAt])
        assertTrue(bansAfter[bans.updatedAt] > bansBefore[bans.updatedAt])
        assertEquals(bansBefore[bans.createdAt], bansAfter[bans.createdAt])
    }

    private fun withDatabase(vendor: Vendor, block: suspend (TestDatabase) -> Unit) {
        runBlocking {
            val db = vendor.container().toTestDatabase(fresh = true)

            try {
                block(db)
            } finally {
                db.close()
            }
        }
    }

    private companion object {
        const val SETTLE_MILLIS = 50L
    }
}
