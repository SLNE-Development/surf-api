package dev.slne.surf.api.paper.placeholder

import dev.slne.surf.api.shared.api.util.InternalSurfApi

private val NAME_PATTERN = Regex("[A-Za-z0-9-]+")

/**
 * Requires [name] to be a valid expansion identifier or placeholder name: ASCII letters, digits
 * and `-`, and not empty.
 *
 * The placeholder plugins reserve every other character: PlaceholderAPI separates with `%`, `{`,
 * `}`, `_` and spaces, and a MiniMessage tag name holds only letters, digits, `-` and `_`.
 *
 * @param name the identifier or name to check
 * @param kind what [name] is, such as "Placeholder name", used in the failure message
 * @throws IllegalArgumentException if [name] is empty or contains another character
 */
@InternalSurfApi
fun requirePlaceholderName(name: String, kind: String) {
    require(name.isNotEmpty()) { "$kind must not be empty" }
    require(NAME_PATTERN.matches(name)) {
        "$kind '$name' contains a character other than ASCII letters, digits and '-'"
    }
}
