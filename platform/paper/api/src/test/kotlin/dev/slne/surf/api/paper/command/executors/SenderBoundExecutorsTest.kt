package dev.slne.surf.api.paper.command.executors

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.coroutine.PaperDispatchersElement
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.*
import org.bukkit.command.CommandSender
import org.bukkit.command.ConsoleCommandSender
import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors
import kotlin.test.assertEquals

/**
 * Guards that a suspending executor on the calling plugin's default scope starts on the thread
 * that owns its sender, and that a scope passed explicitly is left alone.
 */
class SenderBoundExecutorsTest {

    private val mainExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, MAIN) }
    private val entityExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, ENTITY) }
    private val explicitExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, EXPLICIT)
    }
    private val mainDispatcher = mainExecutor.asCoroutineDispatcher()
    private val entityDispatcher = entityExecutor.asCoroutineDispatcher()
    private val explicitDispatcher = explicitExecutor.asCoroutineDispatcher()
    private val player = mockk<Player>()
    private val dispatchers = mockk<PaperDispatchers> {
        every { main } returns mainDispatcher
        every { entity(player) } returns entityDispatcher
    }

    @AfterEach
    fun closeThreads() {
        mainExecutor.shutdownNow()
        entityExecutor.shutdownNow()
        explicitExecutor.shutdownNow()
    }

    @Test
    fun `an entity sender on the default scope starts on the thread of the entity`() {
        assertEquals(ENTITY, threadOf(defaultScope(), player))
    }

    @Test
    fun `an entity executor resumes on the thread of the entity after a suspension point`() {
        val thread = CompletableDeferred<String>()

        defaultScope().launchCommandExecutor(player) {
            withContext(explicitDispatcher) {
                delay(1)
            }

            thread.complete(Thread.currentThread().name.substringBefore(COROUTINE_SUFFIX))
        }

        assertEquals(ENTITY, runBlocking { withTimeout(TIMEOUT_MILLIS) { thread.await() } })
    }

    @Test
    fun `a console sender on the default scope starts on the main thread`() {
        val console = mockk<ConsoleCommandSender>()

        assertEquals(MAIN, threadOf(defaultScope(), console))
        verify(exactly = 0) { dispatchers.entity(any()) }
    }

    @Test
    fun `an entity sender on an explicit scope starts on the dispatcher of that scope`() {
        val scope = CoroutineScope(
            SupervisorJob() +
                explicitDispatcher +
                PaperDispatchersElement(dispatchers),
        )

        assertEquals(EXPLICIT, threadOf(scope, player))
        verify(exactly = 0) { dispatchers.entity(any()) }
    }

    private fun defaultScope(): CoroutineScope {
        return CoroutineScope(
            SupervisorJob() +
                mainDispatcher +
                PaperDispatchersElement(dispatchers) +
                SenderBoundExecutors(),
        )
    }

    private fun threadOf(scope: CoroutineScope, sender: CommandSender): String {
        val thread = CompletableDeferred<String>()

        scope.launchCommandExecutor(sender) {
            thread.complete(Thread.currentThread().name.substringBefore(COROUTINE_SUFFIX))
        }

        return runBlocking { withTimeout(TIMEOUT_MILLIS) { thread.await() } }
    }

    private companion object {
        const val MAIN = "main-thread"
        const val ENTITY = "entity-thread"
        const val EXPLICIT = "explicit-thread"
        const val COROUTINE_SUFFIX = " @"
        const val TIMEOUT_MILLIS = 5_000L
    }
}
