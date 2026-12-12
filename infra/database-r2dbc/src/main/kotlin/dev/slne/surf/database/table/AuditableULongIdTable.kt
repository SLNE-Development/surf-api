package dev.slne.surf.database.table

import dev.slne.surf.database.columns.time.CurrentOffsetDateTime
import dev.slne.surf.database.columns.time.offsetDateTime
import org.jetbrains.exposed.v1.core.dao.id.ULongIdTable

/**
 * A [ULongIdTable] with the timestamp columns `created_at` and `updated_at`, which the database
 * fills.
 *
 * `updated_at` stays current only through the DDL that [createStatement] returns, so create the
 * table with `SchemaUtils`. MariaDB gets an `ON UPDATE CURRENT_TIMESTAMP` clause on the column.
 * PostgreSQL gets the trigger `<table>_set_updated_at`, which runs `surf_set_updated_at()` before
 * every `UPDATE`. A table created by other means, such as a hand-written migration, needs the same
 * clause or trigger.
 */
open class AuditableULongIdTable(name: String = "") : ULongIdTable(name) {
    val createdAt = offsetDateTime("created_at").defaultExpression(CurrentOffsetDateTime)
    val updatedAt = offsetDateTime("updated_at").defaultExpression(CurrentOffsetDateTimeOnUpdate)

    override fun createStatement(): List<String> {
        val statements = super.createStatement()

        return PostgreSQLUpdateHook.modifyStatements(statements, this, updatedAt, tableName)
    }
}
