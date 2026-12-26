package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.spring.ConditionalOnPlugin
import io.github.miniplaceholders.api.Expansion
import io.github.miniplaceholders.api.MiniPlaceholders
import io.github.miniplaceholders.api.resolver.AudienceTagResolver
import net.kyori.adventure.audience.ForwardingAudience
import net.kyori.adventure.pointer.Pointered
import net.kyori.adventure.text.minimessage.tag.Tag
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue
import org.bukkit.entity.Player
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.stereotype.Component

/**
 * Registers expansions with MiniPlaceholders.
 *
 * Present only while MiniPlaceholders 3.0 or later is installed; its types load on the first
 * [create].
 */
@Component
@ConditionalOnPlugin("MiniPlaceholders")
@ConditionalOnClass(AudienceTagResolver::class)
internal class MiniPlaceholdersHook : PlaceholderProviderHook {
    override val pluginName: String get() = "MiniPlaceholders"

    override fun create(definition: ExpansionDefinition): ExpansionHolder {
        return MiniPlaceholdersExpansion(definition)
    }
}

/**
 * The MiniPlaceholders expansion of one [ExpansionDefinition].
 *
 * Every placeholder is an audience placeholder for online players, and one that accepts a missing
 * player is a global placeholder as well. A global placeholder reads the player from the target
 * too, because MiniPlaceholders asks it first when both kinds are combined.
 *
 * A plugin may keep a resolver it got from MiniPlaceholders, so [detach] drops the definition:
 * such a resolver then leaves the placeholders unresolved and references nothing of the plugin
 * that declared them.
 */
internal class MiniPlaceholdersExpansion(definition: ExpansionDefinition) : ExpansionHolder {

    @Volatile
    private var definition: ExpansionDefinition? = definition
    private var expansion: Expansion? = null

    override fun attach() {
        val definition = checkNotNull(definition) { "The expansion was already detached" }
        val builder = Expansion.builder(definition.identifier)
            .author(definition.author)
            .version(definition.version)

        for (placeholder in definition.placeholders) {
            val name = placeholder.name

            builder.audiencePlaceholder(Player::class.java, name) { player, arguments, _ ->
                resolve(name, player, arguments)
            }

            if (!placeholder.requiresPlayer) {
                builder.globalPlaceholder(name) { arguments, context ->
                    resolve(name, playerOf(context.target()), arguments)
                }
            }
        }

        val isTaken = MiniPlaceholders.expansionsAvailable()
            .any { it.name().equals(definition.identifier, ignoreCase = true) }
        check(!isTaken) {
            "MiniPlaceholders already has an expansion named '${definition.identifier}'"
        }

        val built = builder.build()
        built.register()
        expansion = built
    }

    override fun detach() {
        definition = null

        val attached = expansion ?: return
        expansion = null

        if (MiniPlaceholders.expansionByName(attached.name()) === attached) {
            attached.unregister()
        }
    }

    private fun resolve(name: String, player: Player?, arguments: ArgumentQueue): Tag? {
        val placeholder = definition?.placeholder(name) ?: return null
        val component = placeholder.resolveArguments(player, valuesOf(arguments)) ?: return null

        return Tag.selfClosingInserting(component)
    }

    /**
     * Reads every argument from the start, because the global placeholder of the same name may
     * have consumed the queue before.
     */
    private fun valuesOf(arguments: ArgumentQueue): List<String> {
        arguments.reset()
        if (!arguments.hasNext()) return emptyList()

        val values = ArrayList<String>()
        while (arguments.hasNext()) {
            values.add(arguments.pop().value())
        }

        return values
    }

    private tailrec fun playerOf(target: Pointered?): Player? {
        if (target is Player) return target
        if (target !is ForwardingAudience.Single) return null

        return playerOf(target.audience())
    }
}
