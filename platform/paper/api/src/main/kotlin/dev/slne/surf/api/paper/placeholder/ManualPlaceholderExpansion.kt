@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.placeholder

import dev.slne.surf.api.paper.util.getCallingPlugin
import net.kyori.adventure.text.Component
import org.bukkit.OfflinePlayer
import java.util.*

/**
 * An expansion built by hand and registered through [SurfPlaceholderHook].
 *
 * The placeholder `<placeholder>` of the expansion `<identifier>` is requested as
 *
 * - `%<identifier>_<placeholder>_<arg>_<arg>%` through PlaceholderAPI, and
 * - `<identifier_placeholder:arg:arg>` through MiniPlaceholders, for an online player.
 *
 * Both call the [ManualPlaceholder] of that name, ignoring case. Requests without a player stay
 * unresolved. `%<identifier>_%` calls [parseWithNoParams]; MiniPlaceholders has no such request.
 * PlaceholderAPI never resolves `%<identifier>%` without an underscore.
 *
 * surf-api does not catch what a placeholder throws. PlaceholderAPI passes the exception to the
 * code that resolves the placeholder, while MiniMessage leaves a MiniPlaceholders tag as written
 * and logs nothing.
 *
 * A bean of a plugin's context declares its expansion with [PlaceholderExpansion] instead.
 *
 * @property identifier the expansion's identifier; it must consist of ASCII letters, digits and `-`
 * @property placeholder the placeholders, keyed by [ManualPlaceholder.placeholder]; no two names
 * may be equal ignoring case
 * @property author the expansion's author; defaults to the authors of the constructing plugin
 * @property version the expansion's version; defaults to the version of the constructing plugin
 * @property name the expansion's display name
 */
open class ManualPlaceholderExpansion(
    val identifier: String,
    val placeholder: List<ManualPlaceholder>,
    val author: String = getCallingPlugin(1).pluginMeta.authors.joinToString(", "),
    val version: String = getCallingPlugin(1).pluginMeta.version,
    val name: String = identifier,
) {
    init {
        requirePlaceholderName(identifier, "Expansion identifier")

        val names = TreeSet(String.CASE_INSENSITIVE_ORDER)
        for (entry in placeholder) {
            val entryName = entry.placeholder
            require(names.add(entryName)) { "Placeholder '$entryName' is declared twice" }
        }
    }

    /**
     * The placeholders keyed by name.
     */
    val placeholders: Map<String, ManualPlaceholder> = placeholder.associateBy { it.placeholder }

    /**
     * Resolves `%<identifier>_%`, the request without parameters.
     *
     * Called on the thread that resolves the placeholder, which may be any thread.
     *
     * @param player the requesting player
     * @return the replacement, or `null` to leave the placeholder unresolved
     */
    open fun parseWithNoParams(player: OfflinePlayer): Component? = null
}
