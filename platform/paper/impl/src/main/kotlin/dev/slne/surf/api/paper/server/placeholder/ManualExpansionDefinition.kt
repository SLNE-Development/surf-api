package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.paper.placeholder.ManualPlaceholder
import dev.slne.surf.api.paper.placeholder.ManualPlaceholderExpansion
import net.kyori.adventure.text.Component
import org.bukkit.OfflinePlayer

/**
 * Describes this expansion for the hook, with this expansion as its owner.
 *
 * Requests without a player stay unresolved.
 */
internal fun ManualPlaceholderExpansion.define(): ExpansionDefinition {
    return ExpansionDefinition(
        identifier = identifier,
        author = author,
        version = version,
        declared = placeholders.values.map(::ManualDeclaredPlaceholder),
        fallback = { player, request ->
            if (player != null && request.isEmpty()) parseWithNoParams(player) else null
        },
        owner = this,
    )
}

private class ManualDeclaredPlaceholder(
    private val placeholder: ManualPlaceholder,
) : DeclaredPlaceholder {
    override val name: String get() = placeholder.placeholder
    override val requiresPlayer: Boolean get() = true

    override fun resolveRequest(player: OfflinePlayer?, request: String): Component? {
        return resolveArguments(player, request.split('_').drop(1))
    }

    override fun resolveArguments(player: OfflinePlayer?, args: List<String>): Component? {
        if (player == null) return null

        return placeholder.parse(player, args)
    }
}
