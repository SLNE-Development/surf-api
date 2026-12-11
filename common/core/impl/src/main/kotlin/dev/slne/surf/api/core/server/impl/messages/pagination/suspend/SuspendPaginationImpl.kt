package dev.slne.surf.api.core.server.impl.messages.pagination.suspend

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.core.server.impl.messages.pagination.PaginationImpl
import dev.slne.surf.api.core.server.impl.messages.pagination.PaginationImpl.Companion.pages
import dev.slne.surf.api.messages.pagination.*
import kotlinx.coroutines.*
import net.kyori.adventure.text.Component

data class SuspendPaginationImpl<T>(
    private val width: Int,
    private val resultsPerPage: Int,
    private val indent: Int,
    private val renderer: SuspendPaginationRenderer,
    private val title: Component,
    private val rowRenderer: SuspendPaginationRowRenderer<T>,
    private val firstPageButton: PageButton,
    private val previousPageButton: PageButton,
    private val nextPageButton: PageButton,
    private val lastPageButton: PageButton,
    private val clickEventProvider: SuspendPaginationClickEventProvider<T>,
    private val clickScope: CoroutineScope,
) : SuspendPagination<T> {

    companion object {
        private val log = logger()
        private val renderContext = Dispatchers.Default +
            CoroutineName("SuspendPagination-Rendering") +
            CoroutineExceptionHandler { context, throwable ->
                log.atSevere()
                    .withCause(throwable)
                    .log("Failed to render pagination")
            }
    }

    override suspend fun render(
        content: Collection<T>,
        page: Int,
    ): List<Component> {
        return withContext(renderContext) {
            if (content.isEmpty()) {
                return@withContext listOf(renderer.renderEmpty(frameOf(page, 0)))
            }

            val pages = pages(resultsPerPage, content.size)
            val frame = frameOf(page, pages)

            if (page !in 1..pages) {
                return@withContext listOf(renderer.renderUnknownPage(frame))
            }

            val results = mutableListOf<Deferred<Collection<Component>>>()
            coroutineScope {
                results.add(async { listOf(renderer.renderHeader(frame)) })

                PaginationImpl.forEachPageEntry(content, resultsPerPage, page) { value, index ->
                    results.add(async { renderer.renderRow(frame, value, index, rowRenderer) })
                }

                results.add(
                    async {
                        listOf(
                            renderer.renderFooter(
                                frame,
                                firstPageButton,
                                previousPageButton,
                                nextPageButton,
                                lastPageButton,
                            ) { targetPage ->
                                clickEventProvider.getCallback(
                                    clickScope,
                                    targetPage,
                                    this@SuspendPaginationImpl,
                                    content,
                                )
                            },
                        )
                    },
                )
            }

            val finalResults = mutableListOf<Component>()

            for (result in results) {
                finalResults.addAll(result.await())
            }

            finalResults
        }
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
}
