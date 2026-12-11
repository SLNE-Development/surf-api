package dev.slne.surf.api.paper.dialog.composition

import dev.slne.surf.api.paper.dialog.state.DialogState
import dev.slne.surf.api.paper.extensions.server
import io.papermc.paper.dialog.Dialog
import kotlinx.coroutines.CoroutineScope
import java.io.Serial
import java.util.*

private const val MEMORY_CAPACITY = 32

/**
 * Holds the state of one composable dialog and the values [DialogScope.remember] keeps for it.
 *
 * The memo keeps the 32 most recently used entries and drops the least recently used one when
 * another is added, so keys derived from client input cannot grow the store without limit. A
 * dropped value is computed again the next time its key is requested. Access to the memo is
 * synchronized.
 */
class DialogStore<S : DialogState>(
    initialState: S,
    private val playerUuid: UUID,
    private val renderer: suspend DialogScope<S>.() -> Dialog,
    private val scope: CoroutineScope,
) {
    private var currentState: S = initialState
    private var mounted = true

    private class MemoryMap : LinkedHashMap<List<Any?>, Any?>(MEMORY_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<List<Any?>?, Any?>?): Boolean {
            return size > MEMORY_CAPACITY
        }

        companion object {
            @Serial
            private const val serialVersionUID: Long = 2885587185015274472L
        }
    }

    private val memory = MemoryMap()

    suspend fun open() {
        rerender()
    }

    suspend fun update(transform: S.() -> S) {
        currentState = currentState.transform()
        rerender()
    }

    fun getState(): S = currentState

    internal suspend fun rerender() {
        if (!mounted) return

        val dialog = DialogScope(this, scope).renderer()
        findPlayer()?.showDialog(dialog)
    }

    fun <T> remember(key: List<Any?>, value: Any?) {
        synchronized(memory) {
            memory[key] = value
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> recall(key: List<Any?>): T? {
        return synchronized(memory) { memory[key] as? T }
    }

    private fun findPlayer() = server.getPlayer(playerUuid)
}