package dev.slne.surf.api.paper.nms.bridges

import com.destroystokyo.paper.profile.PlayerProfile
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.data.chat.PlayerChatMessageMirror
import dev.slne.surf.api.paper.nms.bridges.data.chat.PlayerChatSessionSnapshot
import dev.slne.surf.api.paper.nms.bridges.data.chat.RemoteChatSessionData
import dev.slne.surf.api.spring.SurfApiBean
import kotlinx.coroutines.CoroutineScope
import net.kyori.adventure.chat.ChatType
import net.kyori.adventure.chat.SignedMessage
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import org.bukkit.inventory.EntityEquipment
import org.bukkit.inventory.ItemStack
import org.jetbrains.annotations.ApiStatus
import java.io.File
import java.nio.file.Path

@NmsUseWithCaution
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfPaperNmsPlayerBridge {

    fun removeAllTrackedEntities(player: Player, swallowExceptions: Boolean = true)
    fun removeAllTrackedPlayers(player: Player, swallowExceptions: Boolean = true)

    fun restoreAllTrackedEntities(player: Player, swallowExceptions: Boolean = true)
    fun restoreAllTrackedPlayers(player: Player, swallowExceptions: Boolean = true)

    fun resyncVehicleState(player: Player, swallowExceptions: Boolean = true): Int
    fun resyncPlayerState(player: Player)

    fun getRemoteChatSessionData(player: Player): RemoteChatSessionData?

    /**
     * Copies the chat state of the player's connection, or returns `null` when the player has no
     * connection or no chat session.
     *
     * Takes both chat locks of the player itself, in the order described at
     * [withMessageSignatureCacheLock]; callers need no lock of their own.
     */
    fun createChatSessionSnapshot(player: Player): PlayerChatSessionSnapshot?

    /**
     * Writes [snapshot] into the chat state of the player's connection.
     *
     * Does nothing when the player has no connection, the snapshot has no chat session or the
     * server cannot validate profile keys. Takes both chat locks of the player itself, in the order
     * described at [withMessageSignatureCacheLock]; callers need no lock of their own.
     */
    fun applyChatSessionSnapshot(player: Player, snapshot: PlayerChatSessionSnapshot)

    /**
     * Runs [block] holding the monitor of the player's message signature cache, the outer chat
     * lock, and returns its result, or `null` without running [block] when the player has no
     * connection.
     *
     * The chat locks are ordered as in the server's
     * `ServerGamePacketListenerImpl.sendPlayerChatMessage`: message signature cache first, then the
     * last-seen message validator. The lock is reentrant, so [block] may call
     * [createChatSessionSnapshot], [applyChatSessionSnapshot] and [sendPlayerChatMessage] for the
     * same player. Signed chat delivery to the player waits while [block] runs; [block] must not
     * wait for work on another thread, such as a tick-thread task or a future, and must not take
     * the lock of a second player.
     */
    fun <T> withMessageSignatureCacheLock(player: Player, block: () -> T): T?

    fun resetPlayerChatState(player: Player, chatSession: RemoteChatSessionData)

    /**
     * Runs [block] in [scope] as a link of the player's chat message chain.
     *
     * Chat links appended after this call wait until the job running [block] completes, in every
     * outcome: success, failure, cancellation before or during [block], or a dispatcher that
     * refuses it. An exception from [block] is logged and does not reach [scope]; a
     * `CancellationException` ends the job as cancelled. Ordering is guaranteed only against
     * other callers of this function, not against links the server appends itself.
     */
    fun runOnChatMessageChain(player: Player, scope: CoroutineScope, block: suspend () -> Unit)

    fun sendSignedMessageWithChangedContent(
        player: Player,
        original: SignedMessage,
        boundChatType: ChatType.Bound,
        unsignedContent: Component,
    )

    fun increaseNextChatIndex(player: Player): Int?

    fun createPlayerChatMessageMirrorFromAdventure(
        adventure: SignedMessage,
        unsignedContent: Component? = adventure.unsignedContent(),
    ): PlayerChatMessageMirror?

    fun createAdventureChatMessageFromMirror(mirror: PlayerChatMessageMirror): SignedMessage

    fun sendPlayerChatMessage(
        receiver: Player,
        message: SignedMessage,
        boundChatType: ChatType.Bound,
    )

    fun getPaperRawChatType(): ChatType

    /**
     * Loads an offline player's inventory and equipment, exposes them for mutation, and persists
     * the modified state back to disk.
     *
     * The player of the [profile] must be offline when this function is called.
     *
     * Warning: behavior is undefined, unsafe, and not supported if the player joins while this
     * operation is running.
     *
     * @param profile the offline player profile whose persisted inventory data should be edited
     * @param edit callback that receives a mutable [PlayerInventoryEdit] snapshot
     */
    suspend fun editOfflineInventory(
        profile: PlayerProfile,
        edit: (PlayerInventoryEdit) -> Unit,
    )

    /**
     * Mutable snapshot used by [editOfflineInventory] to modify a player's persisted inventory
     * and equipment.
     *
     * @property items mutable main inventory contents (expected size: 36)
     * @property equipment mutable equipment view (armor/offhand/main hand)
     */
    data class PlayerInventoryEdit(
        val items: MutableList<ItemStack>,
        val equipment: EntityEquipment,
    )

    /**
     * Retrieves the directory where player data is stored.
     *
     * @return a [File] representing the directory used for storing player data
     */
    fun getPlayerDataDir(): File

    /**
     * Retrieves the file system path used for storing statistical data.
     *
     * @return a [Path] object representing the location where statistical data is stored
     */
    fun getStatsDataPath(): Path
}
