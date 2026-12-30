package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Server
import org.bukkit.block.ShulkerBox
import org.bukkit.enchantments.Enchantment
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.BlockStateMeta
import org.bukkit.inventory.meta.BookMeta
import org.bukkit.inventory.meta.Damageable
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * The inventories `temp-fill-rich` filled, by player name.
 */
@SpringComponent
class TemporaryInventoryRichItems {

    val filled = ConcurrentHashMap<String, List<ItemStack?>>()
}

/**
 * `temp-fill-rich <player> <empty slots>`: fills every slot of the player's inventory, armor,
 * offhand, body armor and saddle included, with an item of its own, most of them with much data,
 * and leaves the comma-separated `empty slots` (or `none`) empty.
 */
@SpringComponent
class TemporaryInventoryRichFillProbe(
    private val plugin: Plugin,
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val items: TemporaryInventoryRichItems,
) : ProbeAction {

    override val name = "temp-fill-rich"

    override suspend fun run(arguments: List<String>): String {
        val (playerName, emptySlots) = arguments
        val player = server.onlinePlayer(playerName)
        val empty = if (emptySlots == "none") {
            emptyList()
        } else {
            emptySlots.split(',').map { it.toInt() }
        }

        withContext(dispatchers.entity(player)) {
            val inventory = player.inventory

            for (slot in 0 until inventory.size) {
                inventory.setItem(slot, if (slot in empty) null else richItem(slot))
            }

            items.filled[playerName] = List(inventory.size) { inventory.getItem(it)?.clone() }
        }

        return "ok"
    }

    private fun richItem(slot: Int): ItemStack {
        return when (slot % 5) {
            0 -> enchantedSword(slot)
            1 -> filledShulkerBox(slot)
            2 -> writtenBook(slot)
            3 -> paperWithData(slot)
            else -> ItemStack(Material.STONE, slot + 1)
        }
    }

    private fun enchantedSword(slot: Int): ItemStack {
        val item = ItemStack(Material.DIAMOND_SWORD)

        item.editMeta { meta ->
            meta.displayName(Component.text("Sword of slot $slot"))
            meta.lore(List(3) { line -> Component.text("Line $line of the sword in slot $slot") })
            meta.addEnchant(Enchantment.SHARPNESS, 3, true)
            (meta as Damageable).damage = slot + 1
        }

        return item
    }

    private fun filledShulkerBox(slot: Int): ItemStack {
        val item = ItemStack(Material.SHULKER_BOX)

        item.editMeta(BlockStateMeta::class.java) { meta ->
            val box = meta.blockState as ShulkerBox

            for (boxSlot in 0 until box.inventory.size) {
                box.inventory.setItem(boxSlot, enchantedSword(slot + boxSlot))
            }

            meta.blockState = box
        }

        return item
    }

    private fun writtenBook(slot: Int): ItemStack {
        val item = ItemStack(Material.WRITTEN_BOOK)

        item.editMeta(BookMeta::class.java) { meta ->
            meta.title = "Rules $slot"
            meta.author = "surf"

            for (page in 0 until BOOK_PAGES) {
                meta.addPages(Component.text("Page $page of the book in slot $slot. ".repeat(6)))
            }
        }

        return item
    }

    private fun paperWithData(slot: Int): ItemStack {
        val item = ItemStack(Material.PAPER)
        val data = ByteArray(DATA_BYTES)
        Random(slot.toLong()).nextBytes(data)

        item.editMeta { meta ->
            meta.persistentDataContainer
                .set(NamespacedKey(plugin, "data"), PersistentDataType.BYTE_ARRAY, data)
        }

        return item
    }

    private companion object {
        const val BOOK_PAGES = 30
        const val DATA_BYTES = 4096
    }
}

/**
 * `temp-compare <player>`: replies the slots, comma-separated, whose item differs from the one
 * `temp-fill-rich` left there, or `none`.
 */
@SpringComponent
class TemporaryInventoryCompareProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val items: TemporaryInventoryRichItems,
) : ProbeAction {

    override val name = "temp-compare"

    override suspend fun run(arguments: List<String>): String {
        val playerName = arguments.single()
        val player = server.onlinePlayer(playerName)
        val filled = items.filled[playerName]
            ?: throw IllegalArgumentException("$playerName was not filled")
        val differing = withContext(dispatchers.entity(player)) {
            filled.indices.filter { player.inventory.getItem(it) != filled[it] }
        }

        return differing.joinToString(",").ifEmpty { "none" }
    }
}

/**
 * `temp-store-entry <player> <base64>`: writes the bytes into the player's persistent data as the
 * entry of surf-api's temporary inventory sessions.
 */
@SpringComponent
class TemporaryInventoryStoreEntryProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "temp-store-entry"

    override suspend fun run(arguments: List<String>): String {
        val (playerName, entry) = arguments
        val player = server.onlinePlayer(playerName)

        withContext(dispatchers.entity(player)) {
            player.persistentDataContainer.set(
                NamespacedKey("surf-api", "temporary_inventory"),
                PersistentDataType.BYTE_ARRAY,
                Base64.getDecoder().decode(entry),
            )
        }

        return "ok"
    }
}

/**
 * `temp-damage <player> <slot>`: replies the item in the slot as `MATERIAL:damage`, or `none`.
 */
@SpringComponent
class TemporaryInventoryDamageProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "temp-damage"

    override suspend fun run(arguments: List<String>): String {
        val (playerName, slot) = arguments
        val player = server.onlinePlayer(playerName)

        return withContext(dispatchers.entity(player)) {
            val item = player.inventory.getItem(slot.toInt())
            val damage = (item?.itemMeta as? Damageable)?.damage

            if (item == null) "none" else "${item.type}:$damage"
        }
    }
}
