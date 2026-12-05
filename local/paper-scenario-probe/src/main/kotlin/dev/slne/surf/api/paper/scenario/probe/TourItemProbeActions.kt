package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.builder.buildItem
import dev.slne.surf.api.paper.builder.buildLore
import dev.slne.surf.api.paper.builder.displayName
import dev.slne.surf.api.paper.builder.meta
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Material
import org.bukkit.Server
import org.bukkit.inventory.ItemStack

/**
 * `item-dsl <player> <slot>`: builds a diamond sword with the item DSL, puts it into the slot of
 * the player's inventory, and replies with what the item holds as `<MATERIAL:amount> name=<name>
 * lore=<line>|<line> unbreakable=<boolean>`, read back from the item that sits in the inventory.
 */
@SpringComponent
class ItemDslProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "item-dsl"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val (playerName, slot) = arguments
            val player = server.onlinePlayer(playerName)
            val sword = buildItem(Material.DIAMOND_SWORD) {
                displayName { text(ITEM_NAME) }
                buildLore {
                    line { text(FIRST_LORE) }
                    +Component.text(SECOND_LORE)
                }
                meta { setUnbreakable(true) }
            }

            withContext(dispatchers.entity(player)) {
                player.inventory.setItem(slot.toInt(), sword)

                describeItem(checkNotNull(player.inventory.getItem(slot.toInt())))
            }
        }
    }

    private fun describeItem(item: ItemStack): String {
        val plain = PlainTextComponentSerializer.plainText()
        val itemName = item.itemMeta.displayName()?.let(plain::serialize)
        val lore = item.itemMeta.lore().orEmpty().joinToString("|") { plain.serialize(it) }
        val isUnbreakable = item.itemMeta.isUnbreakable

        return "${item.describe()} name=$itemName lore=$lore unbreakable=$isUnbreakable"
    }

    companion object {
        const val ITEM_NAME = "TourBlade"
        const val FIRST_LORE = "tour-lore-one"
        const val SECOND_LORE = "tour-lore-two"
    }
}
