package dev.slne.surf.api.paper.server.placeholder

import net.kyori.adventure.text.Component
import org.bukkit.OfflinePlayer
import java.util.*

/**
 * An expansion as [SurfPlaceholderHookImpl] registers it, independent of how it was declared and
 * of the placeholder plugins that serve it.
 *
 * Placeholder names match ignoring case. Immutable after construction.
 *
 * @param declared the declared placeholders; no two names are equal ignoring case
 * @param fallback resolves the requests that name no declared placeholder
 * @property identifier the expansion's identifier, unique across the hook
 * @property author the author reported to the placeholder plugins
 * @property version the version reported to the placeholder plugins
 * @property owner the object that declared the expansion; only the same owner unregisters it
 */
internal class ExpansionDefinition(
    val identifier: String,
    val author: String,
    val version: String,
    declared: Collection<DeclaredPlaceholder>,
    private val fallback: (OfflinePlayer?, String) -> Component?,
    val owner: Any,
) {
    private val placeholdersByName = HashMap<String, DeclaredPlaceholder>()

    init {
        for (placeholder in declared) {
            placeholdersByName[placeholder.name.lookupKey()] = placeholder
        }
    }

    /**
     * The declared placeholders.
     */
    val placeholders: Collection<DeclaredPlaceholder> get() = placeholdersByName.values

    /**
     * Returns the declared placeholder of [name], or `null`.
     */
    fun placeholder(name: String): DeclaredPlaceholder? = placeholdersByName[name.lookupKey()]

    /**
     * Resolves a request written as one string.
     *
     * Called on the thread that resolves the placeholder, which may be any thread.
     *
     * @param player the requesting player, or `null` for a request without one
     * @param request `<name>` or `<name>_<args>`; empty for a request without a name
     * @return the replacement, or `null` to leave the placeholder unresolved
     */
    fun resolve(player: OfflinePlayer?, request: String): Component? {
        val placeholder = placeholder(request.substringBefore('_'))
            ?: return fallback(player, request)

        return placeholder.resolveRequest(player, request)
    }

    private fun String.lookupKey(): String = lowercase(Locale.ROOT)
}

/**
 * One declared placeholder of an [ExpansionDefinition].
 *
 * Called on the thread that resolves the placeholder, which may be any thread.
 */
internal interface DeclaredPlaceholder {

    /**
     * The placeholder's name.
     */
    val name: String

    /**
     * Whether a request without a player always stays unresolved.
     */
    val requiresPlayer: Boolean

    /**
     * Resolves a request written as one string.
     *
     * @param player the requesting player, or `null` for a request without one
     * @param request `<name>` or `<name>_<args>`
     * @return the replacement, or `null` to leave the placeholder unresolved
     */
    fun resolveRequest(player: OfflinePlayer?, request: String): Component?

    /**
     * Resolves a request whose arguments are already separate.
     *
     * @param player the requesting player, or `null` for a request without one
     * @param args the arguments
     * @return the replacement, or `null` to leave the placeholder unresolved
     */
    fun resolveArguments(player: OfflinePlayer?, args: List<String>): Component?
}
