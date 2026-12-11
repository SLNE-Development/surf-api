package dev.slne.surf.api.messages.pagination

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.kyori.adventure.text.event.ClickEvent

fun interface PaginationClickEventProvider<T> {
    fun getCallback(
        targetPage: Int,
        pagination: Pagination<T>,
        content: Collection<T>,
    ): ClickEvent<*>

    companion object {
        private object DEFAULT : PaginationClickEventProvider<Any> {
            override fun getCallback(
                targetPage: Int,
                pagination: Pagination<Any>,
                content: Collection<Any>,
            ): ClickEvent<*> {
                return ClickEvent.callback { clicker ->
                    clicker.sendMessage(pagination.renderComponent(content, targetPage))
                }
            }
        }

        fun <T> default(): PaginationClickEventProvider<T> {
            @Suppress("UNCHECKED_CAST")
            return DEFAULT as PaginationClickEventProvider<T>
        }
    }
}

/**
 * Builds the click event behind a page button of a suspending pagination.
 *
 * The scope passed to [getCallback] is [SuspendPaginationBuilder.clickScope], which has to outlive
 * the message because a click can arrive long after the render returned. Work that the provider
 * launches on it survives the render.
 */
fun interface SuspendPaginationClickEventProvider<T> {
    suspend fun getCallback(
        clickScope: CoroutineScope,
        targetPage: Int,
        pagination: SuspendPagination<T>,
        content: Collection<T>,
    ): ClickEvent<*>

    companion object {
        private object DEFAULT : SuspendPaginationClickEventProvider<Any> {
            override suspend fun getCallback(
                clickScope: CoroutineScope,
                targetPage: Int,
                pagination: SuspendPagination<Any>,
                content: Collection<Any>,
            ): ClickEvent<*> {
                return ClickEvent.callback { clicker ->
                    check(clickScope.isActive) {
                        "The pagination page button for page $targetPage cannot run: its " +
                            "clickScope has already finished."
                    }

                    clickScope.launch {
                        clicker.sendMessage(pagination.renderComponent(content, targetPage))
                    }
                }
            }
        }

        /**
         * Re-renders the target page when the button is clicked.
         *
         * Runs on the scope it is given, which is [SuspendPaginationBuilder.clickScope].
         * A click fails with an [IllegalStateException] when that scope has already finished.
         */
        fun <T> default(): SuspendPaginationClickEventProvider<T> {
            @Suppress("UNCHECKED_CAST")
            return DEFAULT as SuspendPaginationClickEventProvider<T>
        }
    }
}