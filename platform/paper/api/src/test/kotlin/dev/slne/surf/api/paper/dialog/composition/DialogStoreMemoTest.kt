package dev.slne.surf.api.paper.dialog.composition

import dev.slne.surf.api.paper.dialog.state.DialogState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.*
import kotlin.test.assertEquals

/**
 * The memo behind [DialogScope.remember] holds a bounded number of entries, so a client that sends
 * many distinct search strings cannot grow the store of its dialog without limit.
 */
class DialogStoreMemoTest {

    @Test
    fun `a repeated key is computed once`() = runBlocking {
        val scope = dialogScope(this)
        var computations = 0

        repeat(3) {
            scope.remember("search") { computations++ }
        }

        assertEquals(1, computations)
    }

    @Test
    fun `many distinct keys evict the oldest entries`() = runBlocking {
        val scope = dialogScope(this)
        var computations = 0

        repeat(DISTINCT_KEYS) { index ->
            scope.remember("q$index") { computations++ }
        }

        assertEquals(DISTINCT_KEYS, computations)

        scope.remember("q0") { computations++ }

        assertEquals(DISTINCT_KEYS + 1, computations, "the oldest key must have been evicted")
    }

    @Test
    fun `the newest key stays cached after many distinct keys`() = runBlocking {
        val scope = dialogScope(this)
        var computations = 0

        repeat(DISTINCT_KEYS) { index ->
            scope.remember("q$index") { computations++ }
        }

        scope.remember("q${DISTINCT_KEYS - 1}") { computations++ }

        assertEquals(DISTINCT_KEYS, computations)
    }

    @Test
    fun `a key that is read again survives later keys`() = runBlocking {
        val scope = dialogScope(this)
        var computations = 0

        scope.remember("pinned") { computations++ }

        repeat(DISTINCT_KEYS) { index ->
            scope.remember("pinned") { computations++ }
            scope.remember("q$index") { computations++ }
        }

        assertEquals(DISTINCT_KEYS + 1, computations)
    }

    private fun dialogScope(coroutineScope: CoroutineScope): DialogScope<TestState> {
        val store = DialogStore(
            initialState = TestState,
            playerUuid = UUID.randomUUID(),
            renderer = { error("The memo test never renders") },
            scope = coroutineScope,
        )

        return DialogScope(store, coroutineScope)
    }

    private data object TestState : DialogState

    private companion object {
        const val DISTINCT_KEYS = 10_000
    }
}
