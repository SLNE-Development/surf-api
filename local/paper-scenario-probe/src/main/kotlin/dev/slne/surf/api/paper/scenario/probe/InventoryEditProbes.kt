@file:OptIn(NmsUseWithCaution::class)

package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsPlayerBridge
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsPlayerBridge.PlayerInventoryEdit
import dev.slne.surf.api.spring.SpringComponent
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent
import kotlinx.coroutines.*
import kotlinx.coroutines.CancellationException
import net.kyori.adventure.text.Component
import net.minecraft.SharedConstants
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import org.bukkit.Material
import org.bukkit.Server
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.inventory.ItemStack
import java.nio.file.Path
import java.util.*
import java.util.concurrent.*
import kotlin.io.path.exists

/**
 * `offline-profile <name>`: the unique id of the offline-mode player called `name`, whether the
 * player's data file exists and whether the player is online, as
 * `<uuid> exists=<boolean> online=<boolean>`.
 *
 * The server saves a quitting player's file before it removes the player from the player list,
 * so `online=false` after a quit means that save has finished.
 */
@SpringComponent
class OfflineProfileProbe(
    private val server: Server,
    private val bridge: SurfPaperNmsPlayerBridge,
) : ProbeAction {

    override val name = "offline-profile"

    override suspend fun run(arguments: List<String>): String {
        val uuid = server.getOfflinePlayer(arguments.single()).uniqueId
        val isOnline = server.getPlayer(uuid) != null

        return "$uuid exists=${bridge.playerFile(uuid).exists()} online=$isOnline"
    }
}

/**
 * `offline-edit-race <name>`: edits the offline player's inventory twice at the same time, one
 * edit putting a diamond into slot 0 and the other an emerald into slot 1.
 *
 * Both edit callbacks wait at a barrier until the other callback runs too, as two slow
 * concurrent edits would, so each call has read the file before either wrote it. When the edits
 * are serialized the barrier times out for the first call and the second call starts afterwards.
 */
@SpringComponent
class OfflineEditRaceProbe(
    private val server: Server,
    private val bridge: SurfPaperNmsPlayerBridge,
) : ProbeAction {

    override val name = "offline-edit-race"

    override suspend fun run(arguments: List<String>): String {
        val player = server.getOfflinePlayer(arguments.single())
        val profile = server.createProfile(player.uniqueId, player.name)
        val barrier = CyclicBarrier(BOTH_EDITS)

        coroutineScope {
            launch(Dispatchers.Default) {
                bridge.editInventory(profile) { edit ->
                    edit.items[0] = ItemStack(Material.DIAMOND)
                    awaitOtherEdit(barrier)
                }
            }
            launch(Dispatchers.Default) {
                bridge.editInventory(profile) { edit ->
                    edit.items[1] = ItemStack(Material.EMERALD)
                    awaitOtherEdit(barrier)
                }
            }
        }

        return "ok"
    }

    private fun awaitOtherEdit(barrier: CyclicBarrier) {
        try {
            barrier.await(BARRIER_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            // The edits are serialized: the other one starts after this one returned.
        } catch (_: BrokenBarrierException) {
            // The other edit timed out first and broke the barrier.
        }
    }

    private companion object {
        const val BOTH_EDITS = 2
        const val BARRIER_TIMEOUT_MILLIS = 2_000L
    }
}

/**
 * `offline-data-version <mode> <name>`: makes a no-op `editInventory` call for the offline
 * player and replies the `DataVersion` of the player's file before and after it, and the
 * server's current one, as `before=<n|absent> after=<n|absent> current=<n>`.
 *
 * The mode `old` first writes a file whose version is one below the current one; the mode
 * `missing` leaves the player without a file.
 */
@SpringComponent
class OfflineDataVersionProbe(
    private val server: Server,
    private val bridge: SurfPaperNmsPlayerBridge,
) : ProbeAction {

    override val name = "offline-data-version"

    override suspend fun run(arguments: List<String>): String {
        val (mode, playerName) = arguments
        val uuid = server.getOfflinePlayer(playerName).uniqueId
        val profile = server.createProfile(uuid, playerName)
        val current = SharedConstants.getCurrentVersion().dataVersion().version()

        when (mode) {
            "old" -> writeFileWithVersion(uuid, current - 1)
            "missing" -> check(!bridge.playerFile(uuid).exists()) { "$playerName has a file" }
            else -> throw IllegalArgumentException("Unknown mode $mode")
        }

        val before = dataVersion(uuid)

        bridge.editInventory(profile) {}

        return "before=$before after=${dataVersion(uuid)} current=$current"
    }

    private fun writeFileWithVersion(uuid: UUID, version: Int) {
        val tag = CompoundTag()

        tag.putInt(DATA_VERSION, version)
        tag.put("Inventory", ListTag())
        NbtIo.writeCompressed(tag, bridge.playerFile(uuid))
    }

    private fun dataVersion(uuid: UUID): String {
        val file = bridge.playerFile(uuid)

        if (!file.exists()) return "absent"

        val tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap())

        return if (tag.contains(DATA_VERSION)) "${tag.getIntOr(DATA_VERSION, -1)}" else "absent"
    }

    private companion object {
        const val DATA_VERSION = "DataVersion"
    }
}

/**
 * `inventory-edit <mode> <name> [<slot> <material>]`: edits the player's inventory, whether the
 * player is online, logging in or offline, putting one item of `material` with the lore line
 * [EDITED_LORE] into storage slot `slot`.
 *
 * The mode `wait` replies `ok` once the edit returned. The mode `start` starts the edit, replies
 * `started` and keeps it as the player's latest edit; the mode `status` replies `none`,
 * `pending`, `done` or `failed <exception>` for that edit.
 */
@SpringComponent
class InventoryEditProbe(
    private val server: Server,
    private val bridge: SurfPaperNmsPlayerBridge,
    private val scope: CoroutineScope,
) : ProbeAction {

    override val name = "inventory-edit"

    private val startedEdits = ConcurrentHashMap<String, Deferred<Unit>>()

    override suspend fun run(arguments: List<String>): String {
        val mode = arguments.first()
        val playerName = arguments[1]
        val slotAndMaterial = arguments.drop(2)

        return when (mode) {
            "wait" -> {
                edit(playerName, slotAndMaterial)
                "ok"
            }

            "start" -> {
                startedEdits[playerName] = scope.async { edit(playerName, slotAndMaterial) }
                "started"
            }

            "status" -> status(startedEdits[playerName])
            else -> throw IllegalArgumentException("Unknown mode $mode")
        }
    }

    private suspend fun edit(playerName: String, slotAndMaterial: List<String>) {
        val (slot, materialName) = slotAndMaterial
        val uuid = server.getOfflinePlayer(playerName).uniqueId
        val item = ItemStack(material(materialName))

        item.lore(listOf(Component.text(EDITED_LORE)))
        bridge.editInventory(server.createProfile(uuid, playerName)) { edit ->
            edit.items[slot.toInt()] = item
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun status(edit: Deferred<Unit>?): String {
        if (edit == null) return "none"
        if (!edit.isCompleted) return "pending"

        val failure = edit.getCompletionExceptionOrNull()

        return if (failure == null) "done" else "failed $failure"
    }

    companion object {

        /**
         * The lore line of an item that `inventory-edit` put into an inventory.
         */
        const val EDITED_LORE = "inventory-edit"
    }
}

/**
 * `inventory-edit-case <name> <case>`: prepares the player's storage slots with one edit, then
 * runs the edit named `case`, whether the player is online or offline, and replies `ok` or
 * `failed <exception class>`.
 *
 * The preparing edit empties every storage slot and puts one stone into slot 0, dirt into slot 1,
 * cobblestone into [HELD_SLOT] and an oak log into slot 35. The cases:
 * - `main-hand`: sets a diamond as the main hand item.
 * - `main-hand-replaced-slot`: sets a diamond as the main hand item and an emerald as the entry
 *   of [HELD_SLOT].
 * - `main-hand-then-in-place`: sets a diamond as the main hand item, then sets the amount of the
 *   entry of [HELD_SLOT] to 5.
 * - `shorten`: removes every entry after the first two.
 * - `extend`: appends a gold ingot to the entries.
 * - `throw`: sets the amount of entry 0 to 7, replaces entry 1 with an emerald and throws.
 */
@SpringComponent
class InventoryEditCaseProbe(
    private val server: Server,
    private val bridge: SurfPaperNmsPlayerBridge,
) : ProbeAction {

    override val name = "inventory-edit-case"

    override suspend fun run(arguments: List<String>): String {
        val (playerName, case) = arguments
        val uuid = server.getOfflinePlayer(playerName).uniqueId
        val profile = server.createProfile(uuid, playerName)
        val caseEdit = caseEdit(case)

        bridge.editInventory(profile, ::prepare)

        return try {
            bridge.editInventory(profile, caseEdit)
            "ok"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "failed ${e::class.simpleName}"
        }
    }

    private fun prepare(edit: PlayerInventoryEdit) {
        for (slot in edit.items.indices) {
            edit.items[slot] = ItemStack.empty()
        }

        edit.items[0] = ItemStack(Material.STONE)
        edit.items[1] = ItemStack(Material.DIRT)
        edit.items[HELD_SLOT] = ItemStack(Material.COBBLESTONE)
        edit.items[LAST_SLOT] = ItemStack(Material.OAK_LOG)
    }

    private fun caseEdit(case: String): (PlayerInventoryEdit) -> Unit {
        return when (case) {
            "main-hand" -> { edit ->
                edit.equipment.setItemInMainHand(ItemStack(Material.DIAMOND))
            }

            "main-hand-replaced-slot" -> { edit ->
                edit.equipment.setItemInMainHand(ItemStack(Material.DIAMOND))
                edit.items[HELD_SLOT] = ItemStack(Material.EMERALD)
            }

            "main-hand-then-in-place" -> { edit ->
                edit.equipment.setItemInMainHand(ItemStack(Material.DIAMOND))
                edit.items[HELD_SLOT].amount = IN_PLACE_AMOUNT
            }

            "shorten" -> { edit -> edit.items.subList(KEPT_ENTRIES, edit.items.size).clear() }
            "extend" -> { edit -> edit.items.add(ItemStack(Material.GOLD_INGOT)) }
            "throw" -> { edit ->
                edit.items[0].amount = THROWN_AMOUNT
                edit.items[1] = ItemStack(Material.EMERALD)
                throw IllegalStateException("The edit fails on purpose")
            }

            else -> throw IllegalArgumentException("Unknown case $case")
        }
    }

    companion object {

        /**
         * The hotbar slot the player holds while a case runs.
         */
        const val HELD_SLOT = 2

        private const val LAST_SLOT = 35
        private const val IN_PLACE_AMOUNT = 5
        private const val KEPT_ENTRIES = 2
        private const val THROWN_AMOUNT = 7
    }
}

/**
 * `login-hold <mode> <name>`: holds the next login of the player in its configuration phase,
 * after the server accepted the login and before it loads the player's file.
 *
 * The mode `hold` arms the hold; the probe logs the event [ProbeProtocol.LOGIN_HELD] once a login
 * of the player waits in it. The mode `release` lets that login continue, the mode `abort` closes
 * its connection. A held login continues by itself after [HOLD_TIMEOUT_SECONDS].
 */
@SpringComponent
class LoginHoldProbe : ProbeAction, Listener {

    override val name = "login-hold"

    private val log = logger()
    private val holds = ConcurrentHashMap<String, CompletableFuture<HoldOutcome>>()

    override suspend fun run(arguments: List<String>): String {
        val (mode, playerName) = arguments

        when (mode) {
            "hold" -> holds[playerName] = CompletableFuture()
            "release" -> holds.remove(playerName)?.complete(HoldOutcome.RELEASE)
            "abort" -> holds.remove(playerName)?.complete(HoldOutcome.ABORT)
            else -> throw IllegalArgumentException("Unknown mode $mode")
        }

        return "ok"
    }

    @EventHandler
    fun onConfigure(event: AsyncPlayerConnectionConfigureEvent) {
        val playerName = event.connection.profile.name ?: return
        val hold = holds[playerName] ?: return

        log.atInfo()
            .log("%s %s %s", ProbeProtocol.EVENT, ProbeProtocol.LOGIN_HELD, playerName)

        val outcome = try {
            hold.get(HOLD_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            HoldOutcome.RELEASE
        }

        if (outcome == HoldOutcome.ABORT) {
            event.connection.disconnect(Component.text("Login aborted by the scenario test"))
        }
    }

    private enum class HoldOutcome {
        RELEASE,
        ABORT
    }

    private companion object {
        const val HOLD_TIMEOUT_SECONDS = 20L
    }
}

private fun SurfPaperNmsPlayerBridge.playerFile(uuid: UUID): Path {
    return getPlayerDataDir().toPath().resolve("$uuid.dat")
}
