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

/**
 * Player-related operations on the server internals.
 *
 * The tracking functions [removeAllTrackedEntities], [removeAllTrackedPlayers],
 * [restoreAllTrackedEntities], [restoreAllTrackedPlayers] and [resyncVehicleState] handle each
 * tracker or packet on its own: one that throws is skipped, and the remaining ones are still
 * processed.
 */
@NmsUseWithCaution
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfPaperNmsPlayerBridge {

    fun removeAllTrackedEntities(player: Player)
    fun removeAllTrackedPlayers(player: Player)

    fun restoreAllTrackedEntities(player: Player)
    fun restoreAllTrackedPlayers(player: Player)

    fun resyncVehicleState(player: Player): Int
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
     * Chat links appended after this call returns, by surf-api or by the server, wait until the job
     * running [block] completes, in every outcome: success, failure, cancellation before or during
     * [block], or a dispatcher that refuses it. An exception from [block] is logged and does not
     * reach [scope]; a `CancellationException` ends the job as cancelled.
     *
     * The link takes the chain's head with one atomic swap, so it never overwrites a link the
     * server appended before. The server appends to the head without synchronization: an append
     * that races with this call can still drop this link from the chain or bypass it.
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
     * Edits the inventory and equipment of the player, live while the player is online and in the
     * player's data file otherwise.
     *
     * - **Online**, while the server's player list holds the player: [edit] runs on the thread
     *   that owns the player, and the changed storage slots are written back after it returned.
     * - **Offline**: the call loads the player's file, runs [edit] on the calling coroutine and
     *   writes the file under the server's current data version. Offline edits of one player run
     *   one after another, each on the file the previous one wrote, and a login that starts
     *   during one waits for it.
     * - **Logging in**, from the player's allowed pre-login until the player joins or the
     *   connection closes: the call suspends until that outcome and then takes the online or the
     *   offline path. A player who quits before an online [edit] ran is edited offline once the
     *   connection is gone.
     *
     * When [edit] throws, no entry of `items` is written back and no file is written; equipment
     * changes of an online [edit], the main hand included, have applied already.
     *
     * [edit] must not block, wait for another thread or edit the same player again. The call must
     * not be awaited from the login events of the player it edits, nor while it blocks the server
     * thread during that player's login: the login then waits for the call and the call for the
     * login.
     *
     * Cancelling the call ends the wait; an online [edit] already handed to the player's thread may
     * still run. While surf-api shuts down, the call for an online player is cancelled. An offline
     * edit can be lost when the player's connection closes after the server loaded the file and
     * before the player joined, because the server saves the player it loaded.
     *
     * During a temporary inventory session, an online edit changes the temporary inventory, which
     * the session discards when it ends. After a crash during a session, the recovery at the next
     * join replaces the inventory an offline edit wrote.
     *
     * @param profile the player whose inventory is edited
     * @param edit changes the inventory and equipment it receives
     * @throws IllegalArgumentException if [profile] is no Paper profile
     * @throws IllegalStateException if [profile] has no unique id
     */
    suspend fun editInventory(
        profile: PlayerProfile,
        edit: (PlayerInventoryEdit) -> Unit,
    )

    /**
     * The inventory and equipment that one [editInventory] call changes.
     *
     * The entries of [items] are copies. After the edit, each storage slot whose entry was
     * replaced, removed or changed in place takes its entry, the slots past the end of a shortened
     * list are emptied, and entries beyond the 36 storage slots are dropped. The main hand of
     * [equipment] is the selected hotbar slot; when the edit changes both, the entry of [items]
     * wins. Online, changes through [equipment] apply at once.
     *
     * @property items the 36 storage slots, hotbar first; an empty slot holds an empty stack
     * @property equipment the armor, off hand and main hand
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
