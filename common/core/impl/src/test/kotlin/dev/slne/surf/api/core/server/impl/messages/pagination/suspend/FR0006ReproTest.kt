package dev.slne.surf.api.core.server.impl.messages.pagination.suspend

import dev.slne.surf.api.core.server.impl.messages.pagination.InternalPaginationBridgeImpl
import dev.slne.surf.api.messages.pagination.SuspendPaginationRowRenderer
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Regression test for FR-0006: a click on the default next page button after `render()` returned
 * re-renders the target page in the default click scope, surf-api's runtime scope.
 *
 * `FR0009ClickCallbackProvider`, registered as a service in the test resources, records the click
 * callbacks.
 */
class FR0006ReproTest {

    private class RecordingAudience : Audience {
        val received = CopyOnWriteArrayList<Component>()

        override fun sendMessage(message: Component) {
            received.add(message)
        }
    }

    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun cancelRuntimeScope() {
        runBlocking { runtimeScope.coroutineContext.job.cancelAndJoin() }
    }

    @Test
    fun `next page button re-renders page 2 after render returned`() = runTest {
        FR0009RecordedCallbacks.callbacks.clear()
        val bridge = InternalPaginationBridgeImpl(runtimeScope)
        val pagination = bridge.createPaginationBuilderSuspend<Int>().apply {
            title = Component.text("Repro")
            resultsPerPage = 1
            rowRenderer = object : SuspendPaginationRowRenderer<Int> {
                override suspend fun CoroutineScope.renderRow(
                    value: Int,
                    index: Int,
                ): Collection<Component> {
                    return listOf(Component.text("row $value"))
                }
            }
        }.build()

        pagination.render(listOf(1, 2), 1)

        val clickCallbacks = FR0009RecordedCallbacks.callbacks.toList()
        assertEquals(4, clickCallbacks.size, "one callback per page button is expected")

        val audience = RecordingAudience()
        val failures = clickCallbacks.mapNotNull { clickCallback ->
            runCatching { clickCallback.accept(audience) }.exceptionOrNull()
        }

        assertTrue(failures.isEmpty(), "clicking page buttons failed with: $failures")

        withContext(Dispatchers.Default) {
            withTimeout(5.seconds) {
                while (audience.received.none { isPageTwo(it) }) {
                    delay(10)
                }
            }
        }
    }

    private fun isPageTwo(message: Component): Boolean {
        return "row 2" in PlainTextComponentSerializer.plainText().serialize(message)
    }
}
