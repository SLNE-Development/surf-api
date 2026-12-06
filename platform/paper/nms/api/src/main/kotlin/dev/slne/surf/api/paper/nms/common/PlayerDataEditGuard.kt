package dev.slne.surf.api.paper.nms.common

import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import io.papermc.paper.connection.PlayerConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.bukkit.Server
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.AsyncPlayerPreLoginEvent
import org.bukkit.event.player.PlayerJoinEvent
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * Runs edits of a player's data on the live player while the player is online, and on the
 * player's data file while the player is offline.
 *
 * [edit] decides by the player's state:
 * - **Online**, while the server's player list holds the player: the online callback runs on the
 *   thread that owns the player, through surf-api's own [PaperDispatchers].
 * - **Offline**: the offline callback runs under the player's lock. Offline edits of one player
 *   run one after another, and a login that passes the pre-login check while one runs waits for
 *   it, so the server reads the player's file only after the edit wrote it.
 * - **Connecting**, from an allowed [AsyncPlayerPreLoginEvent] until that connection closes, and
 *   **quit**, when the player left before the online callback ran: the edit waits without
 *   holding the player's lock, until [PlayerJoinEvent] or [PlayerConnectionCloseEvent] of the
 *   player or at most [STATE_RECHECK_INTERVAL], and then decides again.
 *
 * A connection counts as connecting only while it is open. When the channel closes after the
 * server read the player's file but before it placed the player in the player list, the guard no
 * longer covers the player, and an offline edit in that window can be overwritten by the save
 * that runs when the server removes the player.
 */
class PlayerDataEditGuard(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : Listener {

    private val playerLocks = ConcurrentHashMap<UUID, PlayerLock>()
    private val connections = ConcurrentHashMap<UUID, HashSet<PlayerConnection>>()
    private val stateWaiters = ConcurrentHashMap<UUID, HashSet<CompletableDeferred<Unit>>>()

    /**
     * The number of players whose lock is held or awaited.
     */
    internal val lockedPlayerCount: Int
        get() = playerLocks.size

    /**
     * The number of players with at least one recorded connection, closed ones not yet dropped
     * included.
     */
    internal val connectingPlayerCount: Int
        get() = connections.size

    /**
     * The number of players for whom an edit waits for a change of the player's state.
     */
    internal val waitingPlayerCount: Int
        get() = stateWaiters.size

    /**
     * Runs one edit of the player's data, with [editOnline] while the player is online and with
     * [editOffline] while the player is offline, waiting while the player is connecting.
     *
     * [editOnline] runs on the thread that owns the player and must neither block nor wait for
     * another thread. [editOffline] runs on the calling coroutine under the player's lock and must
     * not edit the same player again, which would wait for itself.
     *
     * A cancelled call stops waiting and runs no callback afterwards; [editOnline] may still run
     * when the cancellation arrives after it was handed to the player's thread.
     *
     * @throws CancellationException if [editOnline] throws it, or if surf-api's dispatchers reject
     * the online edit while the player is still present, as they do while surf-api shuts down
     */
    suspend fun edit(
        playerUuid: UUID,
        editOnline: (Player) -> Unit,
        editOffline: suspend () -> Unit,
    ) {
        while (true) {
            val waiter = registerWaiter(playerUuid)

            try {
                if (tryEdit(playerUuid, editOnline, editOffline)) return

                withTimeoutOrNull(STATE_RECHECK_INTERVAL) { waiter.await() }
            } finally {
                unregisterWaiter(playerUuid, waiter)
            }
        }
    }

    /**
     * Records the connection of an allowed login, after waiting for a running offline edit of the
     * player.
     *
     * A connection that closed while waiting is not recorded.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onAsyncPlayerPreLogin(event: AsyncPlayerPreLoginEvent) {
        if (event.loginResult != AsyncPlayerPreLoginEvent.Result.ALLOWED) return
        val connection = event.connection

        val playerUuid = event.uniqueId

        runBlocking {
            withPlayerLock(playerUuid) {
                recordOpenConnection(playerUuid, connection)
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPlayerJoin(event: PlayerJoinEvent) {
        wakeWaiters(event.player.uniqueId)
    }

    /**
     * Drops the closed connections of every player, so the guard keeps no closed connection, and
     * wakes the edits that wait for the player whose connection closed.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onPlayerConnectionClose(event: PlayerConnectionCloseEvent) {
        for (playerUuid in connections.keys) {
            forgetClosedConnections(playerUuid)
        }

        wakeWaiters(event.playerUniqueId)
    }

    /**
     * Runs the edit on the path the player's state allows, and returns `false` when the edit has
     * to wait for the state to change.
     */
    private suspend fun tryEdit(
        playerUuid: UUID,
        editOnline: (Player) -> Unit,
        editOffline: suspend () -> Unit,
    ): Boolean {
        val player = server.getPlayer(playerUuid)
        if (player != null) return tryEditOnline(player, editOnline)

        return withPlayerLock(playerUuid) {
            if (isConnected(playerUuid)) return@withPlayerLock false

            editOffline()
            true
        }
    }

    /**
     * Runs [editOnline] on the thread that owns [player], and returns `false` when the player was
     * removed before it ran.
     *
     * A rejected block never started [editOnline]. A player who is still valid after the
     * rejection was not removed, so the dispatchers themselves rejected the work.
     */
    private suspend fun tryEditOnline(player: Player, editOnline: (Player) -> Unit): Boolean {
        var hasStarted = false

        try {
            withContext(dispatchers.entity(player)) {
                hasStarted = true
                editOnline(player)
            }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (hasStarted || player.isValid) throw e

            return false
        }

        return true
    }

    private fun recordOpenConnection(playerUuid: UUID, connection: PlayerConnection) {
        if (!connection.isConnected) return

        connections.compute(playerUuid) { _, open ->
            if (!connection.isConnected) return@compute open

            (open ?: HashSet()).apply { add(connection) }
        }
    }

    private fun isConnected(playerUuid: UUID): Boolean {
        forgetClosedConnections(playerUuid)

        return connections.containsKey(playerUuid) || server.getPlayer(playerUuid) != null
    }

    /**
     * Drops the closed connections of the player, including those of logins that ended before
     * the server fired [PlayerConnectionCloseEvent] for them.
     */
    private fun forgetClosedConnections(playerUuid: UUID) {
        connections.computeIfPresent(playerUuid) { _, open ->
            open.removeIf { connection -> !connection.isConnected }
            open.ifEmpty { null }
        }
    }

    private fun registerWaiter(playerUuid: UUID): CompletableDeferred<Unit> {
        val waiter = CompletableDeferred<Unit>()

        stateWaiters.compute(playerUuid) { _, registered ->
            (registered ?: HashSet()).apply { add(waiter) }
        }

        return waiter
    }

    private fun unregisterWaiter(playerUuid: UUID, waiter: CompletableDeferred<Unit>) {
        stateWaiters.computeIfPresent(playerUuid) { _, registered ->
            registered.remove(waiter)
            registered.ifEmpty { null }
        }
    }

    private fun wakeWaiters(playerUuid: UUID) {
        val woken = stateWaiters.remove(playerUuid) ?: return

        for (waiter in woken) {
            waiter.complete(Unit)
        }
    }

    private suspend inline fun <T> withPlayerLock(playerUuid: UUID, block: () -> T): T {
        val lock = playerLocks.compute(playerUuid) { _, held ->
            (held ?: PlayerLock()).apply { users++ }
        }!!

        try {
            return lock.mutex.withLock { block() }
        } finally {
            playerLocks.computeIfPresent(playerUuid) { _, held ->
                held.users--
                if (held.users == 0) null else held
            }
        }
    }

    /**
     * A lock of one player, kept in [playerLocks] while [users] callers hold or await it.
     *
     * [users] changes only inside the map's atomic compute functions.
     */
    private class PlayerLock {
        val mutex = Mutex()
        var users = 0
    }

    internal companion object {

        /**
         * The longest time a waiting edit goes without deciding again, for state changes that
         * fire no event, such as a login that ends before the server tracks its connection.
         */
        val STATE_RECHECK_INTERVAL = 1.seconds
    }
}
