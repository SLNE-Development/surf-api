package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.spring.ConditionalOnPlugin
import me.clip.placeholderapi.PlaceholderAPIPlugin
import me.clip.placeholderapi.expansion.PlaceholderExpansion
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.springframework.stereotype.Component

/**
 * Registers expansions with PlaceholderAPI.
 *
 * Present only while PlaceholderAPI is installed; PlaceholderAPI's types load when the first
 * holder attaches while PlaceholderAPI is enabled.
 */
@Component
@ConditionalOnPlugin("PlaceholderAPI")
internal class PlaceholderApiHook : PlaceholderProviderHook {
    override val pluginName: String get() = "PlaceholderAPI"

    override fun create(definition: ExpansionDefinition): ExpansionHolder {
        return PlaceholderApiHolder(
            createExpansion = { PlaceholderApiExpansion(definition) },
            isProviderEnabled = { Bukkit.getPluginManager().isPluginEnabled(pluginName) },
        )
    }
}

/**
 * Keeps one expansion in PlaceholderAPI and leaves PlaceholderAPI alone while it is disabled.
 *
 * A disabled PlaceholderAPI resolves no placeholders and may no longer load its classes, although
 * it still references the persistent expansions it held. [attach] therefore does nothing then, not
 * even create the expansion, and [detach] does not touch it. Not thread-safe.
 *
 * @param createExpansion creates the expansion that [attach] registers
 * @param isProviderEnabled whether PlaceholderAPI is enabled
 */
internal class PlaceholderApiHolder(
    private val createExpansion: () -> ExpansionHolder,
    private val isProviderEnabled: () -> Boolean,
) : ExpansionHolder {
    private var expansion: ExpansionHolder? = null

    override fun attach() {
        if (!isProviderEnabled()) return

        val created = createExpansion()
        created.attach()
        expansion = created
    }

    override fun detach() {
        if (!isProviderEnabled()) return

        expansion?.detach()
    }
}

/**
 * The PlaceholderAPI expansion of one [ExpansionDefinition].
 *
 * PlaceholderAPI only takes strings, so a component reaches it as legacy section-sign text.
 *
 * PlaceholderAPI lets a later registration take over an identifier, unregisters by identifier and
 * holds expansions with the same identifier, author and version equal. [detach] therefore
 * unregisters only while PlaceholderAPI holds this very instance, and leaves a replacement
 * registered.
 *
 * @param registeredExpansion the expansion that PlaceholderAPI holds under an identifier
 */
internal class PlaceholderApiExpansion(
    private val definition: ExpansionDefinition,
    private val registeredExpansion: (identifier: String) -> PlaceholderExpansion? = { identifier ->
        PlaceholderAPIPlugin.getInstance().localExpansionManager.getExpansion(identifier)
    },
) : PlaceholderExpansion(), ExpansionHolder {

    override fun getIdentifier(): String = definition.identifier

    override fun getAuthor(): String = definition.author

    override fun getVersion(): String = definition.version

    override fun persist(): Boolean = true

    override fun onRequest(player: OfflinePlayer?, params: String): String? {
        val component = definition.resolve(player, params) ?: return null

        return LegacyComponentSerializer.legacySection().serialize(component)
    }

    override fun attach() {
        check(register()) { "PlaceholderAPI rejected the expansion '${definition.identifier}'" }
    }

    override fun detach() {
        if (registeredExpansion(definition.identifier) === this) {
            unregister()
        }
    }
}
