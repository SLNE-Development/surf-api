package dev.slne.surf.database.columns.time

import dev.slne.surf.database.testing.OutsideUtcVendor
import dev.slne.surf.database.testing.connectionDetails
import dev.slne.surf.database.testing.toTestDatabase
import dev.slne.surf.database.testing.withJvmZone
import kotlinx.coroutines.flow.single
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestamp
import org.jetbrains.exposed.v1.r2dbc.SchemaUtils
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.mappers.R2dbcRegistryTypeMapping
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.testcontainers.junit.jupiter.Testcontainers
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.assertEquals

/**
 * A `SurfDatabaseConfigurer` that replaces `typeMapping` keeps the UTC mapping of Exposed's
 * `timestamp()` columns, with a JVM default zone and a server zone outside UTC.
 */
@Testcontainers(disabledWithoutDocker = true)
class ReplacedTypeMappingIT {

    private class Events : Table("tz_replaced_mapping") {
        val id = integer("id")
        val occurredAt = timestamp("occurred_at")

        override val primaryKey = PrimaryKey(id)
    }

    @ParameterizedTest
    @EnumSource(OutsideUtcVendor::class)
    fun `a replaced type mapping still stores UTC`(vendor: OutsideUtcVendor) = withJvmZone(
        JVM_ZONE,
    ) {
        val details = vendor.container().connectionDetails(fresh = true)
        val testDb = details.toTestDatabase(
            customize = { typeMapping = R2dbcRegistryTypeMapping.default() },
        )
        val events = Events()

        try {
            val read = suspendTransaction(testDb.database) {
                SchemaUtils.create(events)
                events.insert {
                    it[id] = 1
                    it[occurredAt] = OCCURRED
                }
                events.selectAll().single()[events.occurredAt]
            }

            assertEquals(OCCURRED, read)
            assertEquals(
                ChronoUnit.MICROS.between(Instant.EPOCH, OCCURRED),
                vendor.epochMicros(testDb, events.tableName, "occurred_at", 1),
            )
        } finally {
            testDb.close()
        }
    }

    private companion object {
        const val JVM_ZONE = "America/New_York"
        val OCCURRED: Instant = Instant.parse("2030-06-01T12:00:00.123456Z")
    }
}
