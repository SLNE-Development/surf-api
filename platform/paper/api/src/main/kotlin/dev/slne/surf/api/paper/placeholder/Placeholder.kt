package dev.slne.surf.api.paper.placeholder

/**
 * Marks a method that resolves the placeholder [value] of a [PlaceholderExpansion].
 *
 * The method takes the requesting player as its first parameter and optionally the arguments as a
 * second `String` parameter, and returns a `Component?`; `null` leaves the placeholder unresolved.
 *
 * - `OfflinePlayer?` receives every request, including those without a player, as `null`.
 * - A non-null Kotlin `OfflinePlayer` receives only requests with a player; a request without one
 *   stays unresolved without calling the method and without an error.
 * - `Player` receives only requests for an online player; any other request stays unresolved the
 *   same way.
 * - The arguments are joined with `_` and empty without any: `%coins_top_a_b%` and
 *   `<coins_top:a:b>` both pass `a_b`.
 *
 * PlaceholderAPI receives the component as legacy section-sign text, which keeps colors and
 * decorations and drops hover and click events, fonts and insertions. MiniPlaceholders receives the
 * component unchanged, and only knows online players.
 *
 * The method must not be `suspend`. A placeholder plugin calls it on the thread that resolves the
 * placeholder, which may be any thread, so it must be thread-safe.
 *
 * surf-api does not catch what the method throws. PlaceholderAPI passes the exception to the code
 * that resolves the placeholder, while MiniMessage leaves a MiniPlaceholders tag as written and
 * logs nothing.
 *
 * @property value the placeholder's name; it must consist of ASCII letters, digits and `-`
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
annotation class Placeholder(val value: String)
