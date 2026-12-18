package dev.slne.surf.api.messages.pagination

import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import kotlinx.coroutines.CoroutineScope
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.Style
import org.jetbrains.annotations.ApiStatus
import org.jetbrains.annotations.Range
import kotlin.experimental.ExperimentalTypeInference

@ApiStatus.NonExtendable
interface SuspendPaginationBuilder<T> {
    var title: Component
    var rowRenderer: SuspendPaginationRowRenderer<T>

    var width: @Range(from = 3, to = Int.MAX_VALUE.toLong()) Int
    var indent: @Range(from = 0, to = Int.MAX_VALUE.toLong()) Int
    var resultsPerPage: @Range(from = 1, to = Int.MAX_VALUE.toLong()) Int
    var renderer: SuspendPaginationRenderer
    var clickEventProvider: SuspendPaginationClickEventProvider<T>

    /**
     * Scope that runs the click work of the page buttons.
     *
     * It is passed to [clickEventProvider]. A click can arrive long after
     * [SuspendPagination.render] returned, so the scope has to outlive the rendered message.
     *
     * Defaults to surf-api's runtime scope, which lives until the server or runtime shuts down. Set
     * the plugin's scope to tie the click work to the plugin's lifetime.
     */
    var clickScope: CoroutineScope

    var firstPageButton: PageButton
    var previousPageButton: PageButton
    var nextPageButton: PageButton
    var lastPageButton: PageButton

    fun title(block: SurfComponentBuilder.() -> Unit) {
        title = SurfComponentBuilder(block)
    }

    fun rowRenderer(renderer: SuspendPaginationRowRenderer<T>) {
        rowRenderer = renderer
    }

    fun rowRendererSimple(renderer: SuspendPaginationRowRenderer.Simple<T>) {
        rowRenderer = renderer
    }

    fun clickEventProvider(provider: SuspendPaginationClickEventProvider<T>) {
        clickEventProvider = provider
    }

    fun firstPageButton(text: String, enabledStyle: Style, disabledStyle: Style) {
        firstPageButton = PageButton(Component.text(text), enabledStyle, disabledStyle)
    }

    fun previousPageButton(text: String, enabledStyle: Style, disabledStyle: Style) {
        previousPageButton = PageButton(Component.text(text), enabledStyle, disabledStyle)
    }

    fun nextPageButton(text: String, enabledStyle: Style, disabledStyle: Style) {
        nextPageButton = PageButton(Component.text(text), enabledStyle, disabledStyle)
    }

    fun lastPageButton(text: String, enabledStyle: Style, disabledStyle: Style) {
        lastPageButton = PageButton(Component.text(text), enabledStyle, disabledStyle)
    }

    fun build(): SuspendPagination<T>

    companion object {
        @Suppress("DEPRECATION")
        @OptIn(ExperimentalTypeInference::class)
        operator fun <T> invoke(
            @BuilderInference block: SuspendPaginationBuilder<T>.() -> Unit,
        ): SuspendPagination<T> {
            val builder = InternalPaginationBridge.instance.createPaginationBuilderSuspend<T>()
            builder.block()

            return builder.build()
        }

        fun <T> builder(): SuspendPaginationBuilder<T> {
            return InternalPaginationBridge.instance.createPaginationBuilderSuspend()
        }
    }
}

@ApiStatus.NonExtendable
interface PaginationBuilder<T> {
    var title: Component
    var rowRenderer: PaginationRowRenderer<T>

    var width: @Range(from = 3, to = Int.MAX_VALUE.toLong()) Int
    var indent: @Range(from = 0, to = Int.MAX_VALUE.toLong()) Int
    var resultsPerPage: @Range(from = 1, to = Int.MAX_VALUE.toLong()) Int
    var renderer: PaginationRenderer
    var clickEventProvider: PaginationClickEventProvider<T>
    var firstPageButton: PageButton
    var previousPageButton: PageButton
    var nextPageButton: PageButton
    var lastPageButton: PageButton

    fun title(block: SurfComponentBuilder.() -> Unit) {
        title = SurfComponentBuilder(block)
    }

    fun rowRenderer(renderer: PaginationRowRenderer<T>) {
        rowRenderer = renderer
    }

    fun rowRendererSimple(renderer: PaginationRowRenderer.Simple<T>) {
        rowRenderer = renderer
    }

    fun clickEventProvider(provider: PaginationClickEventProvider<T>) {
        clickEventProvider = provider
    }

    fun firstPageButton(text: String, enabledStyle: Style, disabledStyle: Style) {
        firstPageButton = PageButton(Component.text(text), enabledStyle, disabledStyle)
    }

    fun previousPageButton(text: String, enabledStyle: Style, disabledStyle: Style) {
        previousPageButton = PageButton(Component.text(text), enabledStyle, disabledStyle)
    }

    fun nextPageButton(text: String, enabledStyle: Style, disabledStyle: Style) {
        nextPageButton = PageButton(Component.text(text), enabledStyle, disabledStyle)
    }

    fun lastPageButton(text: String, enabledStyle: Style, disabledStyle: Style) {
        lastPageButton = PageButton(Component.text(text), enabledStyle, disabledStyle)
    }

    fun build(): Pagination<T>

    companion object {
        @Suppress("DEPRECATION")
        @OptIn(ExperimentalTypeInference::class)
        operator fun <T> invoke(
            @BuilderInference block: PaginationBuilder<T>.() -> Unit,
        ): Pagination<T> {
            val builder = InternalPaginationBridge.instance.createPaginationBuilder<T>()
            builder.block()

            return builder.build()
        }

        fun <T> builder(): PaginationBuilder<T> {
            return InternalPaginationBridge.instance.createPaginationBuilder()
        }
    }
}
