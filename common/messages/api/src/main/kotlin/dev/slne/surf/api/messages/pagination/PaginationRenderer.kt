package dev.slne.surf.api.messages.pagination

import dev.slne.surf.api.messages.Colors
import dev.slne.surf.api.messages.DefaultFontInfo
import dev.slne.surf.api.messages.adventure.buildText
import dev.slne.surf.api.messages.adventure.plain
import dev.slne.surf.api.messages.adventure.text
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.TextDecoration
import kotlin.math.roundToInt

/**
 * Renders the parts of a [SuspendPagination] page.
 *
 * Every hook receives the [PaginationFrame] of the page being rendered. The defaults delegate to
 * [PaginationRenderer.DEFAULT], except [renderRow] and [renderFooter], which reimplement the
 * rendering.
 */
interface SuspendPaginationRenderer {
    suspend fun renderEmpty(frame: PaginationFrame): Component {
        return PaginationRenderer.DEFAULT.renderEmpty(frame)
    }

    suspend fun renderUnknownPage(frame: PaginationFrame): Component {
        return PaginationRenderer.DEFAULT.renderUnknownPage(frame)
    }

    suspend fun renderHeader(frame: PaginationFrame): Component {
        return PaginationRenderer.DEFAULT.renderHeader(frame)
    }

    suspend fun <T> renderRow(
        frame: PaginationFrame,
        value: T,
        contentIndex: Int,
        renderer: SuspendPaginationRowRenderer<T>,
    ): Collection<Component> {
        return renderer.renderRow(value, contentIndex)
            .map { text(" ".repeat(frame.indent)).append(it) }
    }

    /**
     * Renders the footer, requesting the click events of the four buttons concurrently.
     */
    suspend fun renderFooter(
        frame: PaginationFrame,
        firstPage: PageButton,
        previousPage: PageButton,
        nextPage: PageButton,
        lastPage: PageButton,
        changePageEvent: suspend (Int) -> ClickEvent<*>?,
    ): Component {
        val page = frame.page
        val pages = frame.pages

        return coroutineScope {
            buildText {
                if (page == 1 && pages == 1) {
                    append(renderFooterSingle(frame.width))
                } else {
                    appendNewline()

                    val nav = buildText {
                        val first = async {
                            renderPreviousPageButton(
                                frame,
                                firstPage,
                                changePageEvent(1),
                                enabled = page > 1,
                            )
                        }
                        val prev = async {
                            renderPreviousPageButton(
                                frame,
                                previousPage,
                                changePageEvent(page - 1),
                                enabled = page > 1,
                            )
                        }
                        val next = async {
                            renderNextPageButton(
                                frame,
                                nextPage,
                                changePageEvent(page + 1),
                                enabled = page < pages,
                            )
                        }
                        val last = async {
                            renderNextPageButton(
                                frame,
                                lastPage,
                                changePageEvent(pages),
                                enabled = page < pages,
                            )
                        }

                        append(first.await())
                        append(prev.await())
                        append {
                            info(page)
                            spacer("/")
                            info(pages)
                        }
                        append(next.await())
                        append(last.await())
                    }

                    append(renderFooterLine(frame.width, nav))
                }
            }
        }
    }

    suspend fun renderPreviousPageButton(
        frame: PaginationFrame,
        button: PageButton,
        clickEvent: ClickEvent<*>?,
        enabled: Boolean,
    ): Component {
        return PaginationRenderer.DEFAULT.renderPreviousPageButton(
            frame,
            button,
            clickEvent,
            enabled,
        )
    }

    suspend fun renderNextPageButton(
        frame: PaginationFrame,
        button: PageButton,
        clickEvent: ClickEvent<*>?,
        enabled: Boolean,
    ): Component {
        return PaginationRenderer.DEFAULT.renderNextPageButton(frame, button, clickEvent, enabled)
    }

    data object DEFAULT : SuspendPaginationRenderer
}

/**
 * Renders the parts of a [Pagination] page.
 *
 * Every hook receives the [PaginationFrame] of the page being rendered. Override only the hooks
 * that need to differ; the others keep the default look.
 */
interface PaginationRenderer {

    fun renderEmpty(frame: PaginationFrame): Component {
        return buildText {
            appendInfoPrefix()
            info("Es wurden keine Ergebnisse gefunden.")
        }
    }

    fun renderUnknownPage(frame: PaginationFrame): Component {
        return buildText {
            appendErrorPrefix()
            error("Unbekannte Seite: ")
            variableValue(frame.page)
            error(". Es gibt nur ")
            variableValue(frame.pages)

            if (frame.pages == 1) {
                error(" Seite.")
            } else {
                error(" Seiten.")
            }
        }
    }

    fun renderHeader(frame: PaginationFrame): Component {
        return buildText {
            darkSpacer("*" + "-".repeat(frame.width - 2) + "*", TextDecoration.STRIKETHROUGH)
            appendNewline {
                text(" ".repeat(frame.indent))
                append(frame.title.colorIfAbsent(Colors.PRIMARY))
                decorate(TextDecoration.BOLD)
            }
            appendNewline()
        }
    }

    fun <T> renderRow(
        frame: PaginationFrame,
        value: T,
        contentIndex: Int,
        renderer: PaginationRowRenderer<T>,
    ): Collection<Component> {
        return renderer.renderRow(value, contentIndex)
            .map { text(" ".repeat(frame.indent)).append(it) }
    }

    fun renderFooter(
        frame: PaginationFrame,
        firstPage: PageButton,
        previousPage: PageButton,
        nextPage: PageButton,
        lastPage: PageButton,
        changePageEvent: (Int) -> ClickEvent<*>?,
    ): Component {
        val page = frame.page
        val pages = frame.pages

        return buildText {
            if (page == 1 && pages == 1) {
                append(renderFooterSingle(frame.width))
            } else {
                appendNewline()

                val nav = buildText {
                    append(
                        renderPreviousPageButton(
                            frame,
                            firstPage,
                            changePageEvent(1),
                            enabled = page > 1,
                        ),
                    )
                    append(
                        renderPreviousPageButton(
                            frame,
                            previousPage,
                            changePageEvent(page - 1),
                            enabled = page > 1,
                        ),
                    )
                    append {
                        info(page)
                        spacer("/")
                        info(pages)
                    }
                    append(
                        renderNextPageButton(
                            frame,
                            nextPage,
                            changePageEvent(page + 1),
                            enabled = page < pages,
                        ),
                    )
                    append(
                        renderNextPageButton(
                            frame,
                            lastPage,
                            changePageEvent(pages),
                            enabled = page < pages,
                        ),
                    )
                }

                append(renderFooterLine(frame.width, nav))
            }
        }
    }

    fun renderPreviousPageButton(
        frame: PaginationFrame,
        button: PageButton,
        clickEvent: ClickEvent<*>?,
        enabled: Boolean,
    ): Component {
        return renderPageButton(button, clickEvent, enabled)
    }

    fun renderNextPageButton(
        frame: PaginationFrame,
        button: PageButton,
        clickEvent: ClickEvent<*>?,
        enabled: Boolean,
    ): Component {
        return renderPageButton(button, clickEvent, enabled)
    }

    data object DEFAULT : PaginationRenderer
}

private fun renderPageButton(
    button: PageButton,
    clickEvent: ClickEvent<*>?,
    enabled: Boolean,
): Component {
    val stateStyle = if (enabled) {
        button.enabledStyle.clickEvent(clickEvent)
    } else {
        button.disabledStyle
    }
    val label = button.label

    return buildText {
        appendSpace()
        append(label.style(label.style().merge(stateStyle)))
        appendSpace()
    }
}

private fun renderFooterSingle(width: Int): Component {
    return buildText {
        appendNewline()
        darkSpacer("*" + "-".repeat(width - 2) + "*", TextDecoration.STRIKETHROUGH)
    }
}

private fun renderFooterLine(width: Int, nav: Component): Component {
    return buildText {
        val dashPx = DefaultFontInfo.MINUS.length + 1
        val navPx = DefaultFontInfo.pixelWidth(nav.plain())
        val linePx = (width - 2) * dashPx
        val sidePx = linePx - navPx
        val left = (sidePx / 2.0 / dashPx).roundToInt()
        val right = ((sidePx - left * dashPx.toDouble()) / dashPx).roundToInt()

        darkSpacer("*" + "-".repeat(left), TextDecoration.STRIKETHROUGH)
        append(nav)
        darkSpacer("-".repeat(right) + "*", TextDecoration.STRIKETHROUGH)
    }
}
