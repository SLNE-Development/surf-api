package dev.slne.surf.api.velocity.command.executors

import com.mojang.brigadier.LiteralMessage
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType
import com.velocitypowered.api.command.CommandSource
import dev.jorel.commandapi.CommandAPICommand
import dev.jorel.commandapi.executors.CommandArguments
import dev.jorel.commandapi.executors.CommandExecutor
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors
import kotlin.test.assertEquals

/**
 * Guards that the suspending executors take their scope as a [CoroutineScope] or as a provider,
 * and that a failing executor reports to its sender.
 */
class SuspendCommandExecutorsTest {

    private val threadExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, SCOPE_THREAD)
    }
    private val scope = CoroutineScope(SupervisorJob() + threadExecutor.asCoroutineDispatcher())
    private val command = mockk<CommandAPICommand>(relaxed = true)
    private val sender = mockk<CommandSource>(relaxed = true)
    private val arguments = mockk<CommandArguments>()
    private val registered = slot<CommandExecutor>()

    @AfterEach
    fun closeThread() {
        scope.cancel()
        threadExecutor.shutdownNow()
    }

    @Test
    fun `an executor with a scope runs on the dispatcher of that scope`() {
        val thread = CompletableDeferred<String>()
        captureExecutor()

        command.anyExecutorSuspend(scope) { _, _ -> thread.complete(currentThreadName()) }
        registered.captured.run(sender, arguments)

        assertEquals(SCOPE_THREAD, await(thread))
    }

    @Test
    fun `an executor with a scope provider resolves it when the executor runs`() {
        val thread = CompletableDeferred<String>()
        var requests = 0
        captureExecutor()

        command.anyExecutorSuspend(
            scope = {
                requests++
                scope
            },
        ) { _, _ -> thread.complete(currentThreadName()) }
        assertEquals(0, requests)

        registered.captured.run(sender, arguments)

        assertEquals(SCOPE_THREAD, await(thread))
        assertEquals(1, requests)
    }

    @Test
    fun `a syntax failure of an executor reaches the sender as its message`() {
        val failed = CompletableDeferred<Unit>()
        captureExecutor()
        every { sender.sendMessage(any<Component>()) } answers { failed.complete(Unit) }

        command.anyExecutorSuspend(scope) { _, _ ->
            throw CommandSyntaxException(
                SimpleCommandExceptionType(LiteralMessage(FAILURE)),
                LiteralMessage(FAILURE),
            )
        }
        registered.captured.run(sender, arguments)
        await(failed)

        val component = slot<Component>()
        verify { sender.sendMessage(capture(component)) }
        assertEquals(FAILURE, (component.captured as TextComponent).content())
    }

    private fun captureExecutor() {
        every { command.executes(capture(registered), *anyVararg()) } returns command
    }

    private fun currentThreadName(): String {
        return Thread.currentThread().name.substringBefore(COROUTINE_SUFFIX)
    }

    private fun <T> await(deferred: CompletableDeferred<T>): T {
        return runBlocking { withTimeout(TIMEOUT_MILLIS) { deferred.await() } }
    }

    private companion object {
        const val SCOPE_THREAD = "scope-thread"
        const val COROUTINE_SUFFIX = " @"
        const val FAILURE = "invalid input"
        const val TIMEOUT_MILLIS = 5_000L
    }
}
