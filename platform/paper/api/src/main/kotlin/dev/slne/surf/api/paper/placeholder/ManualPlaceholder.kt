package dev.slne.surf.api.paper.placeholder

import net.kyori.adventure.text.Component
import org.bukkit.OfflinePlayer

/**
 * One placeholder of a [ManualPlaceholderExpansion].
 *
 * @property placeholder the placeholder's name; it must consist of ASCII letters, digits and `-`
 */
abstract class ManualPlaceholder(
    val placeholder: String,
) {
    init {
        requirePlaceholderName(placeholder, "Placeholder name")
    }

    /**
     * Resolves this placeholder for [player].
     *
     * Called on the thread that resolves the placeholder, which may be any thread.
     *
     * @param player the requesting player
     * @param args the request's arguments: PlaceholderAPI splits what follows the name at `_`, and
     * MiniPlaceholders passes the tag's arguments
     * @return the replacement, or `null` to leave the placeholder unresolved
     */
    abstract fun parse(player: OfflinePlayer, args: List<String>): Component?
}
