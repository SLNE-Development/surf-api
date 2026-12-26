package dev.slne.surf.api.paper.placeholder

import org.springframework.stereotype.Component
import kotlin.reflect.KClass

/**
 * Declares an expansion whose placeholders are the [Placeholder] methods of the annotated bean and
 * of the classes in [placeholders].
 *
 * The annotated class is a component of the plugin's context. surf-api registers the expansion with
 * every supported placeholder plugin that is installed when the plugin enables, before its
 * `onEnable` hooks run, and unregisters it when the plugin disables. Without one, the expansion is
 * only validated. A PlaceholderAPI that was disabled while the server runs counts as not
 * installed.
 *
 * The placeholder `<name>` of the expansion `<identifier>` is requested as
 *
 * - `%<identifier>_<name>_<args>%` through PlaceholderAPI, and
 * - `<identifier_name:args>` through MiniPlaceholders.
 *
 * Identifiers and placeholder names match ignoring case. A request for a name that is not declared
 * goes to [PlaceholderExpansionFallback] when the annotated class implements it, and stays
 * unresolved otherwise.
 *
 * ```kotlin
 * @PlaceholderExpansion("coins")
 * class CoinPlaceholders(private val coins: CoinService) {
 *
 *     @Placeholder("balance")
 *     fun balance(player: OfflinePlayer?): Component? = player?.let { coins.balanceText(it) }
 *
 *     @Placeholder("rank")
 *     fun rank(player: Player, args: String): Component = coins.rankBadge(player, args)
 * }
 * ```
 *
 * @property identifier the expansion's identifier, the first part of every placeholder; it must
 * consist of ASCII letters, digits and `-`
 * @property author the expansion's author; blank uses the authors of the owning plugin's
 * `paper-plugin.yml`
 * @property version the expansion's version; blank uses the owning plugin's version
 * @property placeholders further classes declaring [Placeholder] methods. A Kotlin `object`
 * contributes its instance, and a class with a bean in the plugin's context contributes that bean;
 * several matching beans fail the registration. Any other class is instantiated through the
 * context, with its constructor parameters injected, and destroyed when the plugin disables.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Component
annotation class PlaceholderExpansion(
    val identifier: String,
    val author: String = "",
    val version: String = "",
    val placeholders: Array<KClass<*>> = [],
)
