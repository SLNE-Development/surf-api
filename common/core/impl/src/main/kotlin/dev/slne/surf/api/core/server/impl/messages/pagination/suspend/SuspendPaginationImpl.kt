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
                return@withContext renderer.run { listOf(renderEmpty()) }
            }

            val pages = pages(resultsPerPage, content.size)

            if (page !in 1..pages) {
                return@withContext renderer.run { listOf(renderUnknownPage(page, pages)) }
            }

            val results = mutableListOf<Deferred<Collection<Component>>>()
            coroutineScope {
                results.add(
                    async {
                        listOf(
                            renderer.run {
                                renderHeader(
                                    width,
                                    indent,
                                    title,
                                    page,
                                    pages,
                                )
                            },
                        )
                    },
                )

                PaginationImpl.forEachPageEntry(content, resultsPerPage, page) { value, index ->
                    val renderedComponents = renderer.run {
                        async {
                            renderRow(
                                width,
                                indent,
                                page,
                                pages,
                                value,
                                index,
                                rowRenderer,
                            )
                        }
                    }
                    results.add(renderedComponents)
                }

                results.add(
                    async {
                        renderer.run {
                            listOf(
                                renderFooter(
                                    width,
                                    indent,
                                    page,
                                    pages,
                                    firstPageButton,
                                    previousPageButton,
                                    nextPageButton,
                                    lastPageButton,
                                ) { page ->
                                    clickEventProvider.run {
                                        clickScope.getCallback(
                                            page,
                                            this@SuspendPaginationImpl,
                                            content,
                                        )
                                    }
                                },
                            )
                        }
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
}