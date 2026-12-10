package dev.slne.surf.api.paper.inventory.framework.view.pagination

import dev.slne.surf.api.inventory.framework.view.InventoryFrameworkDSL
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.inventory.framework.view.PaginatedSurfViewContext
import me.devnatan.inventoryframework.component.BukkitItemComponentBuilder
import me.devnatan.inventoryframework.component.PaginationStateBuilder
import me.devnatan.inventoryframework.context.Context

/**
 * Configures pagination for the current [PaginatedSurfViewContext].
 *
 * Builds a [PaginationDslBuilder] from the [block] and stores a factory function in the context
 * that creates the [PaginationStateBuilder] when the view is instantiated. The builder must specify
 * at least one source (via [PaginationDslBuilder.source], [PaginationDslBuilder.computedSource],
 * etc.) and an item factory (via [PaginationDslBuilder.itemFactory] or
 * [PaginationDslBuilder.elementFactory]).
 *
 * ```kotlin
 * paginatedSurfView("Items") {
 *     layoutTarget('I')
 *     pagination<String> {
 *         source { listOf("Item A", "Item B", "Item C") }
 *         itemFactory { name ->
 *             withItem(Material.PAPER) {
 *                 itemMeta = itemMeta?.also { it.displayName(Component.text(name)) }
 *             }
 *         }
 *     }
 * }
 * ```
 *
 * @param T the type of items in the pagination source
 * @receiver the [PaginatedSurfViewContext] for the current view DSL scope
 * @param block configuration block applied to a [PaginationDslBuilder]
 * @throws IllegalStateException if no source is configured in [block]
 * @see PaginationDslBuilder
 */
context(ctx: PaginatedSurfViewContext)
fun <T> pagination(block: @InventoryFrameworkDSL PaginationDslBuilder<T>.() -> Unit) {
    val builder = PaginationDslBuilder<T>().apply(block)

    val sourceType = requireNotNull(builder.sourceType) {
        "Pagination source must be configured. " +
            "Use source { }, computedSource { }, asyncSource { }, lazySource { }, " +
            "suspendSource { }, etc."
    }

    ctx.paginationStateBuilder = { view ->
        @Suppress("UNCHECKED_CAST")
        val stateBuilder: PaginationStateBuilder<Context, BukkitItemComponentBuilder, T> =
            when (sourceType) {
                is PaginationSourceType.Static ->
                    view.buildPaginationState(sourceType.provider().toMutableList())

                is PaginationSourceType.Computed ->
                    view.buildComputedPaginationState { c ->
                        sourceType.provider(c).toMutableList()
                    }

                is PaginationSourceType.ComputedAsync ->
                    view.buildComputedAsyncPaginationState { c ->
                        val source = sourceType.provider(c)

                        deliverOnViewerThread(PaperDispatchers.instance, c, source)
                            .thenApply { it.toMutableList() }
                    }

                is PaginationSourceType.Lazy ->
                    view.buildLazyPaginationState { c ->
                        sourceType.provider(c).toMutableList()
                    }

                is PaginationSourceType.LazyAsync ->
                    view.buildLazyAsyncPaginationState { c ->
                        val source = sourceType.provider(c)

                        deliverOnViewerThread(PaperDispatchers.instance, c, source)
                            .thenApply { it.toMutableList() }
                    }
            }

        builder.applyTo(stateBuilder)
        stateBuilder
    }
}
