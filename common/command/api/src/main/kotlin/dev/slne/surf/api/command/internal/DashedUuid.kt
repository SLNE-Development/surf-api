package dev.slne.surf.api.command.internal

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.*

private val DASHED_UUID_PATTERN = Regex(
    "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
    RegexOption.IGNORE_CASE,
)

/**
 * Returns the UUID that [text] is in its dashed form of 36 characters, or `null` if it is none.
 *
 * `UUID.fromString` alone also reads shortened groups, such as `1-1-1-1-1`.
 */
@InternalSurfApi
fun dashedUuidOrNull(text: String): UUID? {
    if (!DASHED_UUID_PATTERN.matches(text)) return null

    return UUID.fromString(text)
}
