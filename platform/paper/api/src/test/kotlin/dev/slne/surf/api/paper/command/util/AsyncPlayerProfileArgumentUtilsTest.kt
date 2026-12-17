package dev.slne.surf.api.paper.command.util

import com.destroystokyo.paper.profile.PlayerProfile
import dev.jorel.commandapi.executors.CommandArguments
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class AsyncPlayerProfileArgumentUtilsTest {
    @Test
    fun `an empty profile list yields null`() {
        val args = argumentsOf(emptyList())

        assertNull(runBlocking { args.awaitAsyncPlayerProfileOrNull("player") })
    }

    @Test
    fun `an absent argument yields null`() {
        val args = CommandArguments(arrayOf(), emptyMap(), arrayOf(), emptyMap(), "/t")

        assertNull(runBlocking { args.awaitAsyncPlayerProfileOrNull("player") })
    }

    @Test
    fun `the first profile is returned`() {
        val first = mockk<PlayerProfile>()
        val args = argumentsOf(listOf(first, mockk()))

        assertSame(first, runBlocking { args.awaitAsyncPlayerProfileOrNull("player") })
    }

    @Test
    fun `the required variant fails for an empty profile list`() {
        val args = argumentsOf(emptyList())

        assertFailsWith<IllegalStateException> {
            runBlocking { args.awaitAsyncPlayerProfile("player") }
        }
    }

    private fun argumentsOf(profiles: List<PlayerProfile>): CommandArguments {
        val future = CompletableFuture.completedFuture(profiles)

        return CommandArguments(
            arrayOf(future),
            mapOf("player" to future),
            arrayOf("player"),
            mapOf("player" to "player"),
            "/t player",
        )
    }
}
