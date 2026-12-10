package dev.slne.surf.api.velocity.command.args

import com.mojang.brigadier.suggestion.SuggestionsBuilder
import com.velocitypowered.api.command.CommandSource
import dev.jorel.commandapi.SuggestionInfo
import dev.jorel.commandapi.arguments.ArgumentSuggestions
import dev.jorel.commandapi.arguments.StringArgument
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Guards the lifecycle of the suggestion coroutines of [SuspendCustomArgument]: one active request
 * per source, cancellation by a newer request or a disconnect, and propagation of a cancelled
 * future to its provider coroutine.
 */
class SuspendCustomArgumentSuggestionsTest {

    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(StandardTestDispatcher(scheduler) + SupervisorJob())
    private val argument = TestArgument(scope)
    private val player = mockk<CommandSource>()
    private val otherPlayer = mockk<CommandSource>()

    @AfterEach
    fun cancelPending() {
        SuggestionRequests.cancelAll(player)
        SuggestionRequests.cancelAll(otherPlayer)
        scope.cancel()
    }

    @Test
    fun `a disconnect cancels the pending provider of the source`() {
        val request = argument.suggestions.suggest(infoOf(player), SuggestionsBuilder("/cmd a", 0))
        val otherRequest = argument.suggestions.suggest(
            infoOf(otherPlayer),
            SuggestionsBuilder("/cmd a", 0),
        )
        scheduler.runCurrent()
        assertEquals(2, argument.activeProviders)

        SuggestionRequests.cancelAll(player)
        scheduler.runCurrent()

        assertTrue(request.isCancelled)
        assertFalse(otherRequest.isDone)
        assertEquals(1, argument.activeProviders)
    }

    @Test
    fun `a disconnect cancels the pending string collection provider of the source`() {
        val request = argument.stringSuggestions.suggest(
            infoOf(player),
            SuggestionsBuilder("/cmd a", 0),
        )
        scheduler.runCurrent()

        SuggestionRequests.cancelAll(player)
        scheduler.runCurrent()

        assertTrue(request.isCancelled)
        assertEquals(0, argument.activeProviders)
    }

    @Test
    fun `finished and cancelled requests leave nothing registered`() {
        val finishing = TestArgument(scope, holdsProvider = false)
        val finished = finishing.suggestions.suggest(
            infoOf(player),
            SuggestionsBuilder("/cmd a", 0),
        )
        val cancelled = argument.suggestions.suggest(
            infoOf(otherPlayer),
            SuggestionsBuilder("/cmd a", 0),
        )
        scheduler.runCurrent()
        assertTrue(finished.isDone)
        assertFalse(SuggestionRequests.hasPending(player))
        assertTrue(SuggestionRequests.hasPending(otherPlayer))

        cancelled.cancel(true)
        scheduler.runCurrent()

        assertFalse(SuggestionRequests.hasPending(otherPlayer))
    }

    @Test
    fun `rapid requests of one source leave one active provider`() {
        val requests = listOf("/cmd a", "/cmd ab", "/cmd abc").map { input ->
            argument.suggestions.suggest(infoOf(player), SuggestionsBuilder(input, 0))
        }
        scheduler.runCurrent()

        assertEquals(1, argument.activeProviders)
        assertTrue(requests[0].isCancelled)
        assertTrue(requests[1].isCancelled)
        assertFalse(requests[2].isDone)
    }

    @Test
    fun `a repeated identical request replaces the previous one`() {
        val first = argument.suggestions.suggest(infoOf(player), SuggestionsBuilder("/cmd a", 0))
        val second = argument.suggestions.suggest(infoOf(player), SuggestionsBuilder("/cmd a", 0))
        scheduler.runCurrent()

        assertEquals(1, argument.activeProviders)
        assertTrue(first.isCancelled)
        assertFalse(second.isDone)
    }

    @Test
    fun `requests of different sources do not cancel each other`() {
        val first = argument.suggestions.suggest(infoOf(player), SuggestionsBuilder("/cmd a", 0))
        val second = argument.suggestions.suggest(
            infoOf(otherPlayer),
            SuggestionsBuilder("/cmd b", 0),
        )
        scheduler.runCurrent()

        assertEquals(2, argument.activeProviders)
        assertFalse(first.isDone)
        assertFalse(second.isDone)
    }

    @Test
    fun `suggestions of one request that complete in parallel are all kept`() {
        val sibling = TestArgument(scope)
        val first = argument.suggestions.suggest(infoOf(player), SuggestionsBuilder("/cmd a", 0))
        val second = sibling.suggestions.suggest(infoOf(player), SuggestionsBuilder("/cmd a", 0))
        scheduler.runCurrent()

        assertEquals(1, argument.activeProviders)
        assertEquals(1, sibling.activeProviders)
        assertFalse(first.isDone)
        assertFalse(second.isDone)
    }

    @Test
    fun `cancelling a suggestion future cancels its provider coroutine`() {
        val request = argument.suggestions.suggest(infoOf(player), SuggestionsBuilder("/cmd a", 0))
        scheduler.runCurrent()
        assertEquals(1, argument.activeProviders)

        request.cancel(true)
        scheduler.runCurrent()

        assertEquals(0, argument.activeProviders)
    }

    @Test
    fun `cancelling a string collection future cancels its provider coroutine`() {
        val request = argument.stringSuggestions.suggest(
            infoOf(player),
            SuggestionsBuilder("/cmd a", 0),
        )
        scheduler.runCurrent()
        assertEquals(1, argument.activeProviders)

        request.cancel(true)
        scheduler.runCurrent()

        assertEquals(0, argument.activeProviders)
    }

    @Test
    fun `a newer request cancels a string collection request of the same source`() {
        val first = argument.stringSuggestions.suggest(
            infoOf(player),
            SuggestionsBuilder("/cmd a", 0),
        )
        val second = argument.stringSuggestions.suggest(
            infoOf(player),
            SuggestionsBuilder("/cmd ab", 0),
        )
        scheduler.runCurrent()

        assertEquals(1, argument.activeProviders)
        assertTrue(first.isCancelled)
        assertFalse(second.isDone)
    }

    private fun infoOf(source: CommandSource): SuggestionInfo<CommandSource> {
        return SuggestionInfo(source, mockk(), "", "")
    }

    private class TestArgument(
        scope: CoroutineScope,
        private val holdsProvider: Boolean = true,
    ) : SuspendCustomArgument<String, String>(StringArgument("value"), scope) {

        var activeProviders = 0
            private set

        val suggestions: ArgumentSuggestions<CommandSource> = HoldingSuggestions()

        val stringSuggestions: ArgumentSuggestions<CommandSource> = stringCollectionSuspend {
            holdUntilCancelled()
            emptyList()
        }

        override suspend fun CoroutineScope.parse(info: CustomArgumentInfo<String>): String {
            return info.input
        }

        private inner class HoldingSuggestions : SuspendArgumentSuggestions() {
            override suspend fun CoroutineScope.suggest(
                info: SuggestionInfo<CommandSource>,
                builder: SuggestionsBuilder,
            ) {
                holdUntilCancelled()
            }
        }

        private suspend fun holdUntilCancelled() {
            activeProviders++
            try {
                if (holdsProvider) {
                    awaitCancellation()
                }
            } finally {
                activeProviders--
            }
        }
    }
}
