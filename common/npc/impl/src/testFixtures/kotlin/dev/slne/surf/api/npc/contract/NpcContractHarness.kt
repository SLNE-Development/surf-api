package dev.slne.surf.api.npc.contract

import dev.slne.surf.api.event.SurfEventBus
import dev.slne.surf.api.npc.*
import dev.slne.surf.api.npc.impl.NpcEquipmentSlot
import dev.slne.surf.api.npc.impl.NpcHand
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import java.util.*

/**
 * A server with one plugin, as the [NpcContract] drives it. Each case gets a new one and closes it.
 *
 * A case calls the harness and its players from one thread, and every call returns once it has
 * taken effect. The harness of a server that ticks on its own runs the case off the tick threads;
 * one whose test ticks it by hand runs the ticks in [runTicks]. A case expects a change only after
 * [runTicks].
 */
interface NpcContractHarness : AutoCloseable {

    /**
     * The NPCs of the plugin.
     */
    val npcs: SurfNpcs

    /**
     * The bus on which the clicks on [npcs] are fired.
     */
    val eventBus: SurfEventBus

    /**
     * Where the cases put their NPCs and players, in a loaded chunk with yaw and pitch `0`.
     *
     * The world is flat and empty at this height for 64 blocks in every direction, so that a
     * player can stand at any offset from here. Cases also use the location 4096 blocks along x,
     * whose chunk nothing keeps loaded before [load].
     */
    val origin: NpcLocation

    /**
     * Returns a new item of the platform, of the item type [type], such as `minecraft:apple`.
     */
    fun createItem(type: Key): Any

    /**
     * Returns a player who has not joined yet. The UUID of the player is known from now on.
     */
    fun newPlayer(): NpcContractPlayer

    /**
     * Returns after [ticks] server ticks.
     */
    fun runTicks(ticks: Int)

    /**
     * Whether the chunk of [location] is loaded.
     */
    fun isLoaded(location: NpcLocation): Boolean

    /**
     * Loads the chunk of [location] and keeps it loaded. Players whom [unload] moved away are back.
     */
    fun load(location: NpcLocation)

    /**
     * Unloads the chunk of [location]. A server that keeps a chunk loaded while a player is near
     * moves such players away until [load].
     */
    fun unload(location: NpcLocation)

    /**
     * Unloads the chunk of [location] and loads it again [ticksUnloaded] ticks after the unload, in
     * the same tick for `0`. The players are where they were afterwards.
     */
    fun reload(location: NpcLocation, ticksUnloaded: Int)

    /**
     * Removes the entities of [npc] from the world, as another plugin would.
     */
    fun removeByOthers(npc: SeenNpc)

    /**
     * Deletes the NPCs of the case and lets its players quit. Nothing of them is left in the world
     * once this returns.
     */
    override fun close()
}

/**
 * A player of a [NpcContractHarness] and what the client of that player was sent.
 *
 * The reads describe the client now. The actions send what a vanilla client sends; the server may
 * handle them only in a following tick.
 */
interface NpcContractPlayer {

    val uuid: UUID

    /**
     * The mannequins that the client shows.
     */
    val seenNpcs: List<SeenNpc>

    /**
     * How many text displays the client shows that ride no mannequin.
     */
    val strayNameTags: Int

    /**
     * How often the server acted on a held item of this player: used it after a right click, or let
     * a left click on the air or a block reach other plugins without denying the use of that item.
     */
    val itemUses: Int

    /**
     * Joins at [location], also again after [quit], and returns once the client has the chunks
     * around it.
     */
    fun join(location: NpcLocation)

    fun quit()

    /**
     * Moves the player to [location] and returns once the client has the chunks around it.
     */
    fun teleport(location: NpcLocation)

    /**
     * Puts a new item of the item type [type] into [hand].
     */
    fun hold(hand: NpcHand, type: Key)

    /**
     * Right-clicks into the air with the item in [hand].
     */
    fun useItem(hand: NpcHand)

    /**
     * Clicks [npc], also one that the client no longer shows, as a forged packet would.
     *
     * A left click is an attack and a swing. A right click is, for each hand, an interaction and,
     * with an item in that hand, its use.
     */
    fun click(npc: SeenNpc, type: NpcInteractionType)
}

/**
 * One NPC body as a client shows it.
 *
 * @property entityId the id of the mannequin, which a respawn changes
 * @property location where the mannequin is, with the yaw of its head and its pitch
 * @property nameTag the text of the text display that rides the mannequin, or `null` without one
 * @property hasNameTagBackground `false` without a name tag
 * @property equipment the item type by slot, without an entry for an empty slot
 * @property animations the animations that the client played on this body, in their order
 */
data class SeenNpc(
    val entityId: Int,
    val location: NpcLocation,
    val nameTag: Component?,
    val hasNameTagBackground: Boolean,
    val skin: NpcSkin?,
    val hiddenSkinParts: Set<NpcSkinPart>,
    val pose: NpcPose,
    val scale: Double,
    val equipment: Map<NpcEquipmentSlot, Key>,
    val animations: List<NpcAnimation>,
)
