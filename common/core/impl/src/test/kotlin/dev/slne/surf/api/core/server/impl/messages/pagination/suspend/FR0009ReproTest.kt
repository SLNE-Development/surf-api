package dev.slne.surf.api.core.server.impl.messages.pagination.suspend

import dev.slne.surf.api.core.server.impl.messages.pagination.InternalPaginationBridgeImpl
import dev.slne.surf.api.messages.pagination.SuspendPaginationRowRenderer
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.event.ClickEvent
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Click callbacks created through [ClickEvent.callback] while the test runs. Filled by
 * [FR0009ClickCallbackProvider], which is registered as a service in the test resources.
 */
object FR0009RecordedCallbacks {
    val callbacks = CopyOnWriteArrayList<ClickCallback<Audience>>()
}

class FR0009ClickCallbackProvider : ClickCallback.Provider {

    override fun create(
        callback: ClickCallback<Audience>,
        options: ClickCallback.Options,
    ): ClickEvent<*> {
        FR0009RecordedCallbacks.callbacks.add(callback)

        return ClickEvent.runCommand("/fr0009")
    }
}

/**
 * Regression test for FR-0009: every default page button re-renders its target page when it is
 * clicked after `render()` returned, because its click work runs in the default click scope,
 * surf-api's runtime scope.
 */
class FR0009ReproTest {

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
    fun `default page buttons re-render after render returned`() = runTest {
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
                while (audience.received.size < clickCallbacks.size) {
                    delay(10)
                }
            }
        }
    }
}
