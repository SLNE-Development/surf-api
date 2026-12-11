package dev.slne.surf.api.core.server.impl.messages.pagination.suspend

import dev.slne.surf.api.core.server.impl.messages.pagination.InternalPaginationBridgeImpl
import dev.slne.surf.api.messages.pagination.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SuspendPaginationFrameTest {

    private val title = Component.text("Frame test")
    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun cancelRuntimeScope() {
        runBlocking { runtimeScope.coroutineContext.job.cancelAndJoin() }
    }

    private class RecordingRenderer : SuspendPaginationRenderer {
        val frames = CopyOnWriteArrayList<Pair<String, PaginationFrame>>()
        val rowIndexes = CopyOnWriteArrayList<Int>()

        override suspend fun renderEmpty(frame: PaginationFrame): Component {
            frames.add("empty" to frame)

            return super.renderEmpty(frame)
        }

        override suspend fun renderUnknownPage(frame: PaginationFrame): Component {
            frames.add("unknown" to frame)

            return super.renderUnknownPage(frame)
        }

        override suspend fun renderHeader(frame: PaginationFrame): Component {
            frames.add("header" to frame)

            return super.renderHeader(frame)
        }

        override suspend fun <T> renderRow(
            frame: PaginationFrame,
            value: T,
            contentIndex: Int,
            renderer: SuspendPaginationRowRenderer<T>,
        ): Collection<Component> {
            frames.add("row" to frame)
            rowIndexes.add(contentIndex)

            return super.renderRow(frame, value, contentIndex, renderer)
        }

        override suspend fun renderFooter(
            frame: PaginationFrame,
            firstPage: PageButton,
            previousPage: PageButton,
            nextPage: PageButton,
            lastPage: PageButton,
            changePageEvent: suspend (Int) -> ClickEvent<*>?,
        ): Component {
            frames.add("footer" to frame)

            return super.renderFooter(
                frame,
                firstPage,
                previousPage,
                nextPage,
                lastPage,
                changePageEvent,
            )
        }

        override suspend fun renderPreviousPageButton(
            frame: PaginationFrame,
            button: PageButton,
            clickEvent: ClickEvent<*>?,
            enabled: Boolean,
        ): Component {
            frames.add("previous" to frame)

            return super.renderPreviousPageButton(frame, button, clickEvent, enabled)
        }

        override suspend fun renderNextPageButton(
            frame: PaginationFrame,
            button: PageButton,
            clickEvent: ClickEvent<*>?,
            enabled: Boolean,
        ): Component {
            frames.add("next" to frame)

            return super.renderNextPageButton(frame, button, clickEvent, enabled)
        }
    }

    private fun builder(renderer: SuspendPaginationRenderer): SuspendPaginationBuilder<Int> {
        val bridge = InternalPaginationBridgeImpl(runtimeScope)

        return bridge.createPaginationBuilderSuspend<Int>().apply {
            title = this@SuspendPaginationFrameTest.title
            width = 40
            indent = 4
            resultsPerPage = 3
            this.renderer = renderer
            rowRenderer = SuspendPaginationRowRenderer { value, _ ->
                listOf(Component.text("row $value"))
            }
        }
    }

    @Test
    fun `every hook of a rendered page receives the frame of that page`() = runTest {
        val renderer = RecordingRenderer()

        builder(renderer).build().render((1..7).toList(), 2)

        val hooks = renderer.frames.map { it.first }
        assertEquals(1, hooks.count { it == "header" })
        assertEquals(3, hooks.count { it == "row" })
        assertEquals(1, hooks.count { it == "footer" })
        assertEquals(2, hooks.count { it == "previous" })
        assertEquals(2, hooks.count { it == "next" })
        for ((hook, frame) in renderer.frames) {
            assertEquals(40, frame.width, "width of $hook")
            assertEquals(4, frame.indent, "indent of $hook")
            assertEquals(2, frame.page, "page of $hook")
            assertEquals(3, frame.pages, "pages of $hook")
            assertEquals(title, frame.title, "title of $hook")
        }
        assertEquals(listOf(3, 4, 5), renderer.rowIndexes.sorted())
    }

    @Test
    fun `empty content renders with page 1 and zero pages`() = runTest {
        val renderer = RecordingRenderer()

        builder(renderer).build().render(emptyList(), 1)

        val frame = renderer.frames.single().also { assertEquals("empty", it.first) }.second
        assertEquals(1, frame.page)
        assertEquals(0, frame.pages)
        assertEquals(title, frame.title)
    }

    @Test
    fun `unknown page keeps the requested page and the real page count`() = runTest {
        val renderer = RecordingRenderer()

        builder(renderer).build().render((1..7).toList(), 9)

        val frame = renderer.frames.single().also { assertEquals("unknown", it.first) }.second
        assertEquals(9, frame.page)
        assertEquals(3, frame.pages)
    }

    @Test
    fun `a lambda renders the rows and the default frame indents them`() = runTest {
        val pagination = builder(SuspendPaginationRenderer.DEFAULT).build()

        val lines = pagination.render((1..7).toList(), 1)
            .map { PlainTextComponentSerializer.plainText().serialize(it) }

        assertEquals("    row 1", lines[1])
        assertTrue(" [<<]  [<] 1/3 [>]  [>>] " in lines.last(), lines.last())
    }
}
