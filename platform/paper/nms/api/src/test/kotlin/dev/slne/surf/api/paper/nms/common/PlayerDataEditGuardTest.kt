package dev.slne.surf.api.paper.nms.common

import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import io.mockk.MockKStubScope
import io.mockk.every
import io.mockk.mockk
import io.papermc.paper.connection.PlayerLoginConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.bukkit.Server
import org.bukkit.entity.Player
import org.bukkit.event.player.AsyncPlayerPreLoginEvent
import org.bukkit.event.player.PlayerJoinEvent
import java.net.InetSocketAddress
import java.util.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext
import kotlin.test.*

class PlayerDataEditGuardTest {

    private val playerUuid = UUID.randomUUID()
    private var isPlayerValid = true
    private val player = mockk<Player> {
        every { uniqueId } returns playerUuid
        every { isValid } answers { isPlayerValid }
    }
    private var onlinePlayer: Player? = null
    private val server = mockk<Server> {
        every { getPlayer(any<UUID>()) } returns null
        every { getPlayer(playerUuid) } answers { onlinePlayer }
    }
    private val playerThread = PlayerThread()
    private val dispatchers = mockk<PaperDispatchers> {
        every { entity(player) } returns playerThread
    }
    private val guard = PlayerDataEditGuard(server, dispatchers)

    @Test
    fun `offline edits of one player run one after another`() = runTest {
        val steps = mutableListOf<String>()
        val releaseFirst = CompletableDeferred<Unit>()

        launch {
            offlineEdit {
                steps += "first started"
                releaseFirst.await()
                steps += "first finished"
            }
        }
        runCurrent()

        val second = launch {
            offlineEdit { steps += "second" }
        }
        runCurrent()

        assertEquals(listOf("first started"), steps)

        releaseFirst.complete(Unit)
        second.join()

        assertEquals(listOf("first started", "first finished", "second"), steps)
    }

    @Test
    fun `offline edits of different players do not wait for each other`() = runTest {
        val releaseFirst = CompletableDeferred<Unit>()

        val first = launch {
            offlineEdit { releaseFirst.await() }
        }
        runCurrent()

        var isOtherEdited = false
        guard.edit(
            playerUuid = UUID.randomUUID(),
            editOnline = { fail("The other player is offline") },
            editOffline = { isOtherEdited = true },
        )

        assertTrue(isOtherEdited)

        releaseFirst.complete(Unit)
        first.join()
    }

    @Test
    fun `an edit of an online player runs on the player's thread`() = runTest {
        onlinePlayer = player
        var editedPlayer: Player? = null

        guard.edit(
            playerUuid = playerUuid,
            editOnline = { target -> editedPlayer = target },
            editOffline = { fail("The player is online") },
        )

        assertSame(player, editedPlayer)
        assertEquals(1, playerThread.dispatchedBlocks.get())
    }

    @Test
    fun `an edit whose player quit before the player's thread ran it reaches the file`() = runTest {
        onlinePlayer = player
        isPlayerValid = false
        playerThread.isRetired = true
        val paths = mutableListOf<String>()

        val edit = launchRecordedEdit(paths)
        runCurrent()

        assertEquals(emptyList(), paths)

        onlinePlayer = null
        guard.onPlayerConnectionClose(connectionClose())
        runCurrent()

        assertTrue(edit.isCompleted)
        assertEquals(listOf(OFFLINE), paths)
    }

    @Test
    fun `an online edit that throws a cancellation runs once and rethrows it`() = runTest {
        onlinePlayer = player
        var calls = 0

        assertFailsWith<CancellationException> {
            guard.edit(
                playerUuid = playerUuid,
                editOnline = {
                    calls++
                    if (calls == 1) throw CancellationException("The edit gave up")
                },
                editOffline = { fail("The player is online") },
            )
        }

        assertEquals(1, calls)
        assertEquals(0, guard.waitingPlayerCount)
    }

    @Test
    fun `an online edit ends when its work is rejected while the player is present`() = runTest {
        onlinePlayer = player
        playerThread.isRetired = true
        val paths = mutableListOf<String>()

        val edit = async {
            guard.edit(
                playerUuid = playerUuid,
                editOnline = { paths += ONLINE },
                editOffline = { paths += OFFLINE },
            )
        }
        runCurrent()

        assertTrue(edit.isCompleted, "The edit still waits for the player to leave")
        assertFailsWith<CancellationException> { edit.await() }
        assertEquals(emptyList(), paths)
        assertEquals(0, guard.waitingPlayerCount)
    }

    @Test
    fun `a closed connection of another player is dropped when any connection closes`() {
        val otherConnection = TestConnection()

        guard.onAsyncPlayerPreLogin(preLogin(otherConnection, playerUuid = UUID.randomUUID()))
        otherConnection.close()

        assertEquals(1, guard.connectingPlayerCount)

        guard.onPlayerConnectionClose(connectionClose())

        assertEquals(0, guard.connectingPlayerCount)
    }

    @Test
    fun `an edit waits while the player is connecting and runs online after the join`() = runTest {
        guard.onAsyncPlayerPreLogin(preLogin(TestConnection()))
        val paths = mutableListOf<String>()

        val edit = launchRecordedEdit(paths)
        runCurrent()

        assertEquals(emptyList(), paths)

        onlinePlayer = player
        guard.onPlayerJoin(join())
        runCurrent()

        assertTrue(edit.isCompleted)
        assertEquals(listOf(ONLINE), paths)
    }

    @Test
    fun `an edit waits while the player is connecting and runs offline once it closed`() = runTest {
        val connection = TestConnection()
        guard.onAsyncPlayerPreLogin(preLogin(connection))
        val paths = mutableListOf<String>()

        val edit = launchRecordedEdit(paths)
        runCurrent()

        assertEquals(emptyList(), paths)

        connection.close()
        guard.onPlayerConnectionClose(connectionClose())
        runCurrent()

        assertTrue(edit.isCompleted)
        assertEquals(listOf(OFFLINE), paths)
    }

    @Test
    fun `a waiting edit notices a login abandoned without a close event`() = runTest {
        val connection = TestConnection()
        guard.onAsyncPlayerPreLogin(preLogin(connection))
        val paths = mutableListOf<String>()

        val edit = launchRecordedEdit(paths)
        runCurrent()
        connection.close()
        runCurrent()

        assertEquals(emptyList(), paths)

        advanceTimeBy(PlayerDataEditGuard.STATE_RECHECK_INTERVAL)
        runCurrent()

        assertTrue(edit.isCompleted)
        assertEquals(listOf(OFFLINE), paths)
    }

    @Test
    fun `a cancelled waiting edit runs nothing and leaves no waiter behind`() = runTest {
        guard.onAsyncPlayerPreLogin(preLogin(TestConnection()))
        val paths = mutableListOf<String>()

        val edit = launchRecordedEdit(paths)
        runCurrent()

        assertEquals(1, guard.waitingPlayerCount)

        edit.cancelAndJoin()

        assertEquals(emptyList(), paths)
        assertEquals(0, guard.waitingPlayerCount)
        assertEquals(0, guard.lockedPlayerCount)
    }

    @Test
    fun `a pre-login proceeds while an edit of the player waits`() = runTest {
        guard.onAsyncPlayerPreLogin(preLogin(TestConnection()))

        val edit = launchRecordedEdit(mutableListOf())
        runCurrent()

        val secondLogin = thread { guard.onAsyncPlayerPreLogin(preLogin(TestConnection())) }
        secondLogin.join(LOGIN_WAIT_MILLIS)

        assertFalse(secondLogin.isAlive, "The pre-login waited for the waiting edit")

        edit.cancelAndJoin()
    }

    @Test
    fun `an abandoned login without a close event leaves offline edits possible`() = runTest {
        val connection = TestConnection()

        guard.onAsyncPlayerPreLogin(preLogin(connection))
        connection.close()

        assertEquals(OFFLINE, recordedEdit())
    }

    @Test
    fun `a denied login leaves offline edits possible`() = runTest {
        val event = preLogin(TestConnection(), AsyncPlayerPreLoginEvent.Result.KICK_BANNED)

        guard.onAsyncPlayerPreLogin(event)

        assertEquals(OFFLINE, recordedEdit())
    }

    @Test
    fun `a pre-login without a connection leaves offline edits possible`() = runTest {
        guard.onAsyncPlayerPreLogin(preLogin(connection = null))

        assertEquals(OFFLINE, recordedEdit())
    }

    @Test
    fun `a login waits for a running offline edit of the player`() {
        loginDuringRunningEdit(TestConnection()) { login ->
            assertTrue(login.isAlive, "The login did not wait for the running edit")
        }

        assertEquals(1, guard.connectingPlayerCount)
    }

    @Test
    fun `a login whose connection closed while it waited for an edit is not recorded`() {
        val connection = TestConnection()

        loginDuringRunningEdit(connection) { connection.close() }

        assertEquals(0, guard.connectingPlayerCount)
    }

    @Test
    fun `the lock of a player is released after an edit, also after a failed one`() = runTest {
        offlineEdit {}

        assertEquals(0, guard.lockedPlayerCount)

        assertFailsWith<IllegalStateException> {
            offlineEdit { error("edit failed") }
        }

        assertEquals(0, guard.lockedPlayerCount)
    }

    private suspend fun offlineEdit(block: suspend () -> Unit) {
        guard.edit(
            playerUuid = playerUuid,
            editOnline = { fail("The player is offline") },
            editOffline = block,
        )
    }

    /**
     * Edits the player and returns which path the edit took, [ONLINE] or [OFFLINE].
     */
    private suspend fun recordedEdit(): String {
        val paths = mutableListOf<String>()

        guard.edit(
            playerUuid = playerUuid,
            editOnline = { paths += ONLINE },
            editOffline = { paths += OFFLINE },
        )

        return paths.single()
    }

    /**
     * Starts an edit of the player that adds the path it takes, [ONLINE] or [OFFLINE], to
     * [paths].
     */
    private fun TestScope.launchRecordedEdit(paths: MutableList<String>): Job {
        return launch {
            guard.edit(
                playerUuid = playerUuid,
                editOnline = { paths += ONLINE },
                editOffline = { paths += OFFLINE },
            )
        }
    }

    /**
     * Fires a pre-login for [connection] while an offline edit of the player runs, calls
     * [whileLoginWaits] once the login had time to reach the player's lock, then lets the edit
     * and the login finish.
     */
    private fun loginDuringRunningEdit(
        connection: PlayerLoginConnection,
        whileLoginWaits: (Thread) -> Unit,
    ) {
        val editStarted = CompletableDeferred<Unit>()
        val releaseEdit = CompletableDeferred<Unit>()

        runBlocking(Dispatchers.Default) {
            val edit = launch {
                offlineEdit {
                    editStarted.complete(Unit)
                    releaseEdit.await()
                }
            }
            editStarted.await()

            val login = thread { guard.onAsyncPlayerPreLogin(preLogin(connection)) }
            login.join(LOGIN_WAIT_MILLIS)
            whileLoginWaits(login)

            releaseEdit.complete(Unit)
            edit.join()
            login.join()
        }
    }

    private fun preLogin(
        connection: PlayerLoginConnection?,
        result: AsyncPlayerPreLoginEvent.Result = AsyncPlayerPreLoginEvent.Result.ALLOWED,
        playerUuid: UUID = this.playerUuid,
    ): AsyncPlayerPreLoginEvent {
        return mockk {
            every { loginResult } returns result
            every { uniqueId } returns playerUuid
            stubConnection(connection)
        }
    }

    /**
     * Stubs [AsyncPlayerPreLoginEvent.getConnection] to return [connection].
     *
     * paper-api declares the getter non-null, but the event's deprecated constructors leave it
     * `null`.
     */
    @Suppress("UNCHECKED_CAST")
    private fun AsyncPlayerPreLoginEvent.stubConnection(connection: PlayerLoginConnection?) {
        val stub = every { this@stubConnection.connection }

        (stub as MockKStubScope<PlayerLoginConnection?, *>) returns connection
    }

    private fun join(): PlayerJoinEvent {
        return mockk {
            every { player } returns this@PlayerDataEditGuardTest.player
        }
    }

    private fun connectionClose(): PlayerConnectionCloseEvent {
        return PlayerConnectionCloseEvent(playerUuid, PLAYER_NAME, InetSocketAddress(0), false)
    }

    private class TestConnection(
        private val delegate: PlayerLoginConnection = mockk(),
    ) : PlayerLoginConnection by delegate {

        @Volatile
        private var isOpen = true

        override fun isConnected(): Boolean = isOpen

        fun close() {
            isOpen = false
        }
    }

    /**
     * Stands in for the thread that owns the player: runs each block at once, or, once
     * [isRetired], rejects it as Paper's dispatchers reject the work of a removed entity.
     */
    private class PlayerThread : CoroutineDispatcher() {

        @Volatile
        var isRetired = false

        val dispatchedBlocks = AtomicInteger()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatchedBlocks.incrementAndGet()

            if (isRetired) {
                context.cancel()
            }

            block.run()
        }
    }

    private companion object {
        const val PLAYER_NAME = "InventoryEditor"
        const val LOGIN_WAIT_MILLIS = 300L
        const val ONLINE = "online"
        const val OFFLINE = "offline"
    }
}
