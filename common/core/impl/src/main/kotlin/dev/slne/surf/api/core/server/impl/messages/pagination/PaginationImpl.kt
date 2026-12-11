package dev.slne.surf.api.core.server.impl.messages.pagination

import dev.slne.surf.api.messages.pagination.*
import net.kyori.adventure.text.Component

data class PaginationImpl<T>(
    private val width: Int,
    private val resultsPerPage: Int,
    private val indent: Int,
    private val renderer: PaginationRenderer,
    private val title: Component,
    private val rowRenderer: PaginationRowRenderer<T>,
    private val firstPageButton: PageButton,
    private val previousPageButton: PageButton,
    private val nextPageButton: PageButton,
    private val lastPageButton: PageButton,
    private val clickEventProvider: PaginationClickEventProvider<T>,
) : Pagination<T> {

    override fun render(
        content: Collection<T>,
        page: Int,
    ): List<Component> {
        if (content.isEmpty()) {
            return listOf(renderer.renderEmpty(frameOf(page, 0)))
        }

        val pages = pages(resultsPerPage, content.size)
        val frame = frameOf(page, pages)

        if (page !in 1..pages) {
            return listOf(renderer.renderUnknownPage(frame))
        }

        val results = mutableListOf<Component>()
        results.add(renderer.renderHeader(frame))

        forEachPageEntry(content, resultsPerPage, page) { value, index ->
            results.addAll(renderer.renderRow(frame, value, index, rowRenderer))
        }

        results.add(
            renderer.renderFooter(
                frame,
                firstPageButton,
                previousPageButton,
                nextPageButton,
                lastPageButton,
            ) { targetPage -> clickEventProvider.getCallback(targetPage, this, content) },
        )

        return results
    }

    private fun frameOf(page: Int, pages: Int): PaginationFrame {
        return PaginationFrame(
            width = width,
            indent = indent,
            page = page,
            pages = pages,
            title = title,
        )
    }

    companion object {
        fun pages(pageSize: Int, count: Int): Int = (count + pageSize - 1) / pageSize

        inline fun <T> forEachPageEntry(
            content: Collection<T>,
            pageSize: Int,
            page: Int,
            consumer: (T, Int) -> Unit,
        ) {
            val size = content.size
            val start = pageSize * (page - 1)
            val end = pageSize * page

            if (content is List<T> && content is RandomAccess) {
                for (i in start until end.coerceAtMost(size)) {
                    consumer(content[i], i)
                }
            } else {
                val iterator = content.iterator()
                repeat(start) { iterator.next() }

                for (i in start until end.coerceAtMost(size)) {
                    consumer(iterator.next(), i)
                }
            }
        }
    }
}
