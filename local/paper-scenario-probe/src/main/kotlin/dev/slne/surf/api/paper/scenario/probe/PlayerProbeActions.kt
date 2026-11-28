package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import org.bukkit.*
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.springframework.stereotype.Component

/**
 * `inventory <player>`: the player's inventory as the server sees it, read on the player's thread.
 *
 * Replies `held=<hotbar slot> cursor=<item> view=<open inventory type> slots=<slot:item,...>`, with
 * items as `MATERIAL:amount`, the cursor as `AIR` when empty, `view=CRAFTING` when no container is
 * open, and `slots=none` for an empty inventory.
 */
@Component
class InventoryProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "inventory"

    override suspend fun run(arguments: List<String>): String {
        val player = server.onlinePlayer(arguments.single())

        return withContext(dispatchers.entity(player)) { describe(player) }
    }

    private fun describe(player: Player): String {
        val inventory = player.inventory
        val slots = (0 until inventory.size)
            .mapNotNull { slot ->
                inventory.getItem(slot)
                    ?.takeUnless { it.isEmpty }
                    ?.let { "$slot:${it.describe()}" }
            }
            .ifEmpty { listOf("none") }
            .joinToString(",")
        val view = player.openInventory.topInventory.type

        return "held=${inventory.heldItemSlot} cursor=${player.itemOnCursor.describe()} " +
            "view=$view slots=$slots"
    }
}

/**
 * `give <player> <slot> <material> <amount> [<pdc key>]`: puts an item into a slot of the player's
 * inventory.
 *
 * With a key such as `surfscenarioprobe:marked`, the item's persistent data container holds that
 * key with a byte value.
 */
@Component
class GiveProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "give"

    override suspend fun run(arguments: List<String>): String {
        val (playerName, slot, material, amount) = arguments
        val player = server.onlinePlayer(playerName)
        val item = ItemStack(material(material), amount.toInt())
        val pdcKey = arguments.getOrNull(PDC_KEY_ARGUMENT)

        if (pdcKey != null) {
            item.editPersistentDataContainer { pdc ->
                pdc.set(parseKey(pdcKey), PersistentDataType.BYTE, 1)
            }
        }

        withContext(dispatchers.entity(player)) {
            player.inventory.setItem(slot.toInt(), item)
        }

        return "ok"
    }

    private companion object {
        const val PDC_KEY_ARGUMENT = 4
    }
}

/**
 * `position <player>`: the block position of the player's feet, as `<x> <y> <z>`.
 */
@Component
class PositionProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "position"

    override suspend fun run(arguments: List<String>): String {
        val player = server.onlinePlayer(arguments.single())
        val location = withContext(dispatchers.entity(player)) { player.location }

        return "${location.blockX} ${location.blockY} ${location.blockZ}"
    }
}

/**
 * `place <player> <material>`: sets the block two blocks east of the player's feet, within reach,
 * and replies with its position as `<x> <y> <z>`.
 */
@Component
class PlaceProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "place"

    override suspend fun run(arguments: List<String>): String {
        val (playerName, material) = arguments
        val player = server.onlinePlayer(playerName)
        val location = withContext(dispatchers.entity(player)) {
            player.location.add(EAST_OFFSET, 0.0, 0.0)
        }

        withContext(dispatchers.region(location)) {
            location.block.type = material(material)
        }

        return "${location.blockX} ${location.blockY} ${location.blockZ}"
    }

    private companion object {
        const val EAST_OFFSET = 2.0
    }
}

/**
 * `teleport <player> <x> <y> <z>`: teleports the player to the centre of the block at the position
 * in the player's world.
 */
@Component
class TeleportProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "teleport"

    override suspend fun run(arguments: List<String>): String {
        val (playerName, x, y, z) = arguments
        val player = server.onlinePlayer(playerName)

        val teleport = withContext(dispatchers.entity(player)) {
            val destination = Location(
                player.world,
                x.toInt() + BLOCK_CENTRE,
                y.toDouble(),
                z.toInt() + BLOCK_CENTRE,
            )

            player.teleportAsync(destination)
        }

        check(teleport.await()) { "The teleport of $playerName was cancelled." }

        return "ok"
    }

    private companion object {
        const val BLOCK_CENTRE = 0.5
    }
}

/**
 * `kill <player>`: sets the player's health to zero, so the player dies as from any damage.
 */
@Component
class KillProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "kill"

    override suspend fun run(arguments: List<String>): String {
        val player = server.onlinePlayer(arguments.single())

        withContext(dispatchers.entity(player)) {
            player.health = 0.0
        }

        return "ok"
    }
}

/**
 * `game-mode <player> <mode>`: sets the player's game mode, such as `CREATIVE`.
 */
@Component
class GameModeProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "game-mode"

    override suspend fun run(arguments: List<String>): String {
        val (playerName, mode) = arguments
        val player = server.onlinePlayer(playerName)

        withContext(dispatchers.entity(player)) {
            player.gameMode = GameMode.valueOf(mode)
        }

        return "ok"
    }
}

/**
 * `clear-data <player>`: removes every key from the player's persistent data container, as a
 * plugin that wipes player data may.
 */
@Component
class ClearDataProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "clear-data"

    override suspend fun run(arguments: List<String>): String {
        val player = server.onlinePlayer(arguments.single())

        withContext(dispatchers.entity(player)) {
            val container = player.persistentDataContainer

            for (key in container.keys) {
                container.remove(key)
            }
        }

        return "ok"
    }
}

/**
 * The online player called [name], or an exception that becomes the request's error.
 */
internal fun Server.onlinePlayer(name: String): Player {
    return getPlayerExact(name) ?: throw IllegalArgumentException("$name is not online")
}

internal fun material(name: String): Material {
    return Material.matchMaterial(name) ?: throw IllegalArgumentException("no material $name")
}

internal fun parseKey(key: String): NamespacedKey {
    return NamespacedKey.fromString(key) ?: throw IllegalArgumentException("no key $key")
}

/**
 * The item as `MATERIAL:amount`, or `AIR` when the stack is empty.
 */
internal fun ItemStack.describe(): String {
    return if (isEmpty) "AIR" else "${type.name}:$amount"
}
