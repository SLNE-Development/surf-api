package dev.slne.surf.api.core.server.impl.messages.pagination

import dev.slne.surf.api.messages.pagination.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentIteratorType
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.Style
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaginationFrameTest {

    private val title = Component.text("Frame test")

    private class RecordingRenderer : PaginationRenderer {
        val frames = ArrayList<Pair<String, PaginationFrame>>()
        val rowIndexes = ArrayList<Int>()

        override fun renderEmpty(frame: PaginationFrame): Component {
            frames.add("empty" to frame)

            return super.renderEmpty(frame)
        }

        override fun renderUnknownPage(frame: PaginationFrame): Component {
            frames.add("unknown" to frame)

            return super.renderUnknownPage(frame)
        }

        override fun renderHeader(frame: PaginationFrame): Component {
            frames.add("header" to frame)

            return super.renderHeader(frame)
        }

        override fun <T> renderRow(
            frame: PaginationFrame,
            value: T,
            contentIndex: Int,
            renderer: PaginationRowRenderer<T>,
        ): Collection<Component> {
            frames.add("row" to frame)
            rowIndexes.add(contentIndex)

            return super.renderRow(frame, value, contentIndex, renderer)
        }

        override fun renderFooter(
            frame: PaginationFrame,
            firstPage: PageButton,
            previousPage: PageButton,
            nextPage: PageButton,
            lastPage: PageButton,
            changePageEvent: (Int) -> ClickEvent<*>?,
        ): Component {
            frames.add("footer" to frame)

            return super.renderFooter(
                frame = frame,
                firstPage = firstPage,
                previousPage = previousPage,
                nextPage = nextPage,
                lastPage = lastPage,
                changePageEvent = changePageEvent,
            )
        }

        override fun renderPreviousPageButton(
            frame: PaginationFrame,
            button: PageButton,
            clickEvent: ClickEvent<*>?,
            enabled: Boolean,
        ): Component {
            frames.add("previous" to frame)

            return super.renderPreviousPageButton(frame, button, clickEvent, enabled = enabled)
        }

        override fun renderNextPageButton(
            frame: PaginationFrame,
            button: PageButton,
            clickEvent: ClickEvent<*>?,
            enabled: Boolean,
        ): Component {
            frames.add("next" to frame)

            return super.renderNextPageButton(frame, button, clickEvent, enabled = enabled)
        }
    }

    private fun builder(renderer: PaginationRenderer): PaginationBuilderImpl<Int> {
        return PaginationBuilderImpl<Int>().apply {
            title = this@PaginationFrameTest.title
            width = 40
            indent = 4
            resultsPerPage = 3
            this.renderer = renderer
            rowRenderer = PaginationRowRenderer { value, _ -> listOf(Component.text("row $value")) }
        }
    }

    private fun labelOf(button: Component): TextComponent {
        return button.iterable(ComponentIteratorType.DEPTH_FIRST)
            .filterIsInstance<TextComponent>()
            .single { it.content() == "go" }
    }

    private fun plain(component: Component): String {
        return PlainTextComponentSerializer.plainText().serialize(component)
    }

    @Test
    fun `every hook of a rendered page receives the frame of that page`() {
        val renderer = RecordingRenderer()

        builder(renderer).build().render((1..7).toList(), 2)

        val expected = PaginationFrame(width = 40, indent = 4, page = 2, pages = 3, title = title)
        assertEquals(
            listOf("header", "row", "row", "row", "footer", "previous", "previous", "next", "next"),
            renderer.frames.map { it.first },
        )
        for ((hook, frame) in renderer.frames) {
            assertEquals(expected.width, frame.width, "width of $hook")
            assertEquals(expected.indent, frame.indent, "indent of $hook")
            assertEquals(expected.page, frame.page, "page of $hook")
            assertEquals(expected.pages, frame.pages, "pages of $hook")
            assertEquals(expected.title, frame.title, "title of $hook")
        }
        assertEquals(listOf(3, 4, 5), renderer.rowIndexes)
    }

    @Test
    fun `empty content renders with page 1 and zero pages`() {
        val renderer = RecordingRenderer()

        builder(renderer).build().render(emptyList(), 1)

        val frame = renderer.frames.single().also { assertEquals("empty", it.first) }.second
        assertEquals(40, frame.width)
        assertEquals(4, frame.indent)
        assertEquals(1, frame.page)
        assertEquals(0, frame.pages)
        assertEquals(title, frame.title)
    }

    @Test
    fun `unknown page keeps the requested page and the real page count`() {
        val renderer = RecordingRenderer()

        builder(renderer).build().render((1..7).toList(), 9)

        val frame = renderer.frames.single().also { assertEquals("unknown", it.first) }.second
        assertEquals(9, frame.page)
        assertEquals(3, frame.pages)
        assertEquals(title, frame.title)
    }

    @Test
    fun `the default frame indents rows and prints the unknown page counts`() {
        val pagination = builder(PaginationRenderer.DEFAULT).build()

        val rows = pagination.render((1..7).toList(), 1).map(::plain)
        assertEquals("    row 1", rows[1])
        assertEquals("    row 3", rows[3])

        val unknown = plain(pagination.render((1..7).toList(), 9).single())
        assertTrue("Unbekannte Seite: 9. Es gibt nur 3 Seiten." in unknown, unknown)
    }

    @Test
    fun `the default footer lists the four buttons around the page counter`() {
        val pagination = builder(PaginationRenderer.DEFAULT).build()
        val footer = plain(pagination.render((1..7).toList(), 2).last())

        assertTrue(" [<<]  [<] 2/3 [>]  [>>] " in footer, footer)
    }

    @Test
    fun `button state style wins over the style of the label and the click event is attached`() {
        val button = PageButton(
            label = Component.text("go", NamedTextColor.RED, TextDecoration.BOLD),
            enabledStyle = Style.style(NamedTextColor.GREEN),
            disabledStyle = Style.style(NamedTextColor.GRAY),
        )
        val frame = PaginationFrame(width = 40, indent = 2, page = 2, pages = 3, title = title)
        val click = ClickEvent.runCommand("/page 3")

        val enabled = PaginationRenderer.DEFAULT.renderNextPageButton(
            frame,
            button,
            click,
            enabled = true,
        )
        val disabled = PaginationRenderer.DEFAULT.renderNextPageButton(
            frame,
            button,
            click,
            enabled = false,
        )

        val enabledLabel = labelOf(enabled)
        assertEquals(NamedTextColor.GREEN, enabledLabel.color())
        assertEquals(TextDecoration.State.TRUE, enabledLabel.decoration(TextDecoration.BOLD))
        assertEquals(click, enabledLabel.clickEvent())

        val disabledLabel = labelOf(disabled)
        assertEquals(NamedTextColor.GRAY, disabledLabel.color())
        assertNull(disabledLabel.clickEvent())
    }

    @Test
    fun `click event provider is asked for the target page of every button`() {
        val targets = ArrayList<Int>()
        val builder = builder(PaginationRenderer.DEFAULT)
        builder.clickEventProvider = PaginationClickEventProvider { targetPage, _, _ ->
            targets.add(targetPage)

            ClickEvent.runCommand("/page $targetPage")
        }

        builder.build().render((1..7).toList(), 2)

        assertEquals(listOf(1, 1, 3, 3), targets.sorted())
    }
}
