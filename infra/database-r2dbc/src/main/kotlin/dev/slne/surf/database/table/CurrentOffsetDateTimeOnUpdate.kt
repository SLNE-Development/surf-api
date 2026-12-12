package dev.slne.surf.database.table

import dev.slne.surf.database.columns.time.CurrentTimestampBase
import dev.slne.surf.database.columns.time.OffsetDateTimeColumnType
import java.time.OffsetDateTime

/**
 * The default of `updated_at` in the auditable tables: the current time, which MariaDB also sets on
 * every `UPDATE`.
 */
internal object CurrentOffsetDateTimeOnUpdate : CurrentTimestampBase<OffsetDateTime>(
    OffsetDateTimeColumnType.INSTANCE,
    includeUpdate = true,
)
