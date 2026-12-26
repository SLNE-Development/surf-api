package dev.slne.surf.api.paper.placeholder

import net.kyori.adventure.text.Component
import org.bukkit.OfflinePlayer

/**
 * Resolves the requests of a [PlaceholderExpansion] that no [Placeholder] method handles.
 *
 * Implemented by the class annotated with [PlaceholderExpansion]; the classes in
 * [PlaceholderExpansion.placeholders] are not consulted. Only PlaceholderAPI asks for placeholders
 * that are not declared, so MiniPlaceholders never calls it.
 */
interface PlaceholderExpansionFallback {

    /**
     * Resolves a request without a placeholder name or with an unknown one.
     *
     * Called on the thread that resolves the placeholder, which may be any thread.
     *
     * @param player the requesting player, or `null` for a request without one
     * @param params everything after `<identifier>_`, empty for `%<identifier>_%`
     * @return the replacement, or `null` to leave the placeholder unresolved
     */
    fun onRequest(player: OfflinePlayer?, params: String): Component?
}
