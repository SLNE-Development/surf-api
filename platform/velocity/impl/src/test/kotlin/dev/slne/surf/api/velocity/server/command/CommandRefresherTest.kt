package dev.slne.surf.api.velocity.server.command

import com.velocitypowered.api.proxy.Player
import dev.slne.surf.api.velocity.server.VelocityCtd
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CompletableFuture
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class CommandRefresherTest {

    private val player = mockk<Player> { every { username } returns "Notch" }

    @BeforeTest
    fun mockProxy() {
        mockkObject(VelocityCtd)
        every { VelocityCtd.sendAvailableCommands(any()) } returns sent()
    }

    @AfterTest
    fun restoreProxy() {
        unmockkObject(VelocityCtd)
    }

    @Test
    fun `calls that arrive together send the list of a player once`() = runTest {
        val refresher = CommandRefresher(this)

        repeat(100) { refresher.refresh(player) }
        advanceUntilIdle()

        verify(exactly = 1) { VelocityCtd.sendAvailableCommands(player) }
    }

    @Test
    fun `each player gets a list of their own`() = runTest {
        val other = mockk<Player>()
        val refresher = CommandRefresher(this)

        refresher.refresh(player)
        refresher.refresh(other)
        advanceUntilIdle()

        verify(exactly = 1) { VelocityCtd.sendAvailableCommands(player) }
        verify(exactly = 1) { VelocityCtd.sendAvailableCommands(other) }
    }

    @Test
    fun `calls during a send lead to one more send after it`() = runTest {
        val first = CompletableFuture<Void>()
        every { VelocityCtd.sendAvailableCommands(player) } returnsMany listOf(first, sent())
        val refresher = CommandRefresher(this)
        refresher.refresh(player)
        advanceTimeBy(1.seconds)

        refresher.refresh(player)
        refresher.refresh(player)
        advanceTimeBy(1.seconds)
        verify(exactly = 1) { VelocityCtd.sendAvailableCommands(player) }

        first.complete(null)
        advanceUntilIdle()

        verify(exactly = 2) { VelocityCtd.sendAvailableCommands(player) }
    }

    @Test
    fun `a failed send does not stop later refreshes`() = runTest {
        every { VelocityCtd.sendAvailableCommands(player) } throws IllegalStateException("broken")
        val refresher = CommandRefresher(this)
        refresher.refresh(player)
        advanceUntilIdle()

        refresher.refresh(player)
        advanceUntilIdle()

        verify(exactly = 2) { VelocityCtd.sendAvailableCommands(player) }
    }

    @Test
    fun `an error of a send does not stop later refreshes`() = runTest {
        val failed = CompletableFuture.failedFuture<Void>(NoClassDefFoundError("broken"))
        every { VelocityCtd.sendAvailableCommands(player) } returnsMany listOf(failed, sent())
        val refresher = CommandRefresher(this)
        refresher.refresh(player)
        advanceUntilIdle()

        refresher.refresh(player)
        advanceUntilIdle()

        verify(exactly = 2) { VelocityCtd.sendAvailableCommands(player) }
    }

    @Test
    fun `a send that never completes does not hold back later refreshes`() = runTest {
        every { VelocityCtd.sendAvailableCommands(player) } returnsMany
                listOf(CompletableFuture(), sent())
        val refresher = CommandRefresher(this)
        refresher.refresh(player)
        advanceUntilIdle()

        refresher.refresh(player)
        advanceUntilIdle()

        verify(exactly = 2) { VelocityCtd.sendAvailableCommands(player) }
    }

    private fun sent(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)
}
