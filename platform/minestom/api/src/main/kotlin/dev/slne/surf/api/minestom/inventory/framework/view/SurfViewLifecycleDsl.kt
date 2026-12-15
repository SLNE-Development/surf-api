package dev.slne.surf.api.minestom.inventory.framework.view

import dev.slne.surf.api.inventory.framework.view.InventoryFrameworkDSL
import dev.slne.surf.api.minestom.inventory.framework.view.container.dsl.ViewContainerModificationContext
import dev.slne.surf.api.minestom.inventory.framework.view.settings.builder.PaginatedViewSettingsBuilder
import dev.slne.surf.api.minestom.inventory.framework.view.settings.builder.SimpleViewSettingsBuilder
import dev.slne.surf.api.minestom.inventory.framework.view.settings.builder.paginatedViewSettings
import dev.slne.surf.api.minestom.inventory.framework.view.settings.builder.simpleViewSettings
import me.devnatan.inventoryframework.ViewConfigBuilder
import me.devnatan.inventoryframework.context.*

/**
 * Registers the `onInit` lifecycle callback for this view.
 *
 * The [block] is called during [AbstractSurfView.onViewInit] with both the [ViewRef] and a
 * [ViewConfigBuilder] as context receivers. Use it to configure the view's layout, size,
 * or title programmatically.
 *
 * ```kotlin
 * surfView("My View") {
 *     onInit {
 *         layout {
 *             +"XXXXXXXXX"
 *         }
 *     }
 * }
 * ```
 *
 * @receiver the [AbstractSurfViewContext] for the current view DSL scope
 * @param block the init callback to register
 * @throws IllegalStateException if this view declared `onInit { }` before
 */
context(ctx: AbstractSurfViewContext<ViewRef>)
fun <ViewRef : AbstractSurfViewRef> onInit(
    block: context(ViewRef) (@InventoryFrameworkDSL ViewConfigBuilder).() -> Unit,
) {
    check(ctx.onInit == null) { declaredTwice("onInit") }

    ctx.onInit = block
}

/**
 * Registers the `onOpen` lifecycle callback for this view.
 *
 * The [block] is called during [AbstractSurfView.onViewOpen] with both the [ViewRef] and an
 * [OpenContext] as context receivers.
 *
 * ```kotlin
 * surfView("My View") {
 *     onOpen { open ->
 *         if (!player.hasPermission("myPlugin.view")) open.cancel()
 *     }
 * }
 * ```
 *
 * @receiver the [AbstractSurfViewContext] for the current view DSL scope
 * @param block the open callback to register
 * @throws IllegalStateException if this view declared `onOpen { }` before
 */
context(ctx: AbstractSurfViewContext<ViewRef>)
fun <ViewRef : AbstractSurfViewRef> onOpen(
    block: context(ViewRef) (@InventoryFrameworkDSL OpenContext).() -> Unit,
) {
    check(ctx.onOpen == null) { declaredTwice("onOpen") }

    ctx.onOpen = block
}

/**
 * Registers the `onFirstRender` lifecycle callback for this view.
 *
 * The [block] is called during [AbstractSurfView.onViewRender] with both the [ViewRef] and a
 * [RenderContext] as context receivers. Use it to place items into the inventory slots.
 *
 * ```kotlin
 * surfView("My View") {
 *     onFirstRender {
 *         slot(4, 2) { withItem(Material.DIAMOND) }
 *     }
 * }
 * ```
 *
 * @receiver the [AbstractSurfViewContext] for the current view DSL scope
 * @param block the render callback to register
 * @throws IllegalStateException if this view declared `onFirstRender { }` before
 */
context(ctx: AbstractSurfViewContext<ViewRef>)
fun <ViewRef : AbstractSurfViewRef> onFirstRender(
    block: context(ViewRef) (@InventoryFrameworkDSL RenderContext).() -> Unit,
) {
    check(ctx.onFirstRender == null) { declaredTwice("onFirstRender") }

    ctx.onFirstRender = block
}

/**
 * Registers the `onClick` lifecycle callback for this view.
 *
 * The [block] is called during [AbstractSurfView.onViewClick] with both the [ViewRef] and a
 * [SlotClickContext] as context receivers.
 *
 * ```kotlin
 * surfView("My View") {
 *     onClick { click ->
 *         click.cancel()
 *     }
 * }
 * ```
 *
 * @receiver the [AbstractSurfViewContext] for the current view DSL scope
 * @param block the click callback to register
 * @throws IllegalStateException if this view declared `onClick { }` before
 */
context(ctx: AbstractSurfViewContext<ViewRef>)
fun <ViewRef : AbstractSurfViewRef> onClick(
    block: context(ViewRef) (@InventoryFrameworkDSL SlotClickContext).() -> Unit,
) {
    check(ctx.onClick == null) { declaredTwice("onClick") }

    ctx.onClick = block
}

/**
 * Registers the `onClose` lifecycle callback for this view.
 *
 * The [block] is called during [AbstractSurfView.onViewClose] with both the [ViewRef] and a
 * [CloseContext] as context receivers.
 *
 * ```kotlin
 * surfView("My View") {
 *     onClose { close ->
 *         if (!allowClose) close.cancel()
 *     }
 * }
 * ```
 *
 * @receiver the [AbstractSurfViewContext] for the current view DSL scope
 * @param block the close callback to register
 * @throws IllegalStateException if this view declared `onClose { }` before
 */
context(ctx: AbstractSurfViewContext<ViewRef>)
fun <ViewRef : AbstractSurfViewRef> onClose(
    block: context(ViewRef) (@InventoryFrameworkDSL CloseContext).() -> Unit,
) {
    check(ctx.onClose == null) { declaredTwice("onClose") }

    ctx.onClose = block
}

/**
 * Registers the `onUpdate` lifecycle callback for this view.
 *
 * The [block] is called during [AbstractSurfView.onViewUpdate] with both the [ViewRef] and a
 * generic [Context] as context receivers. Use it to refresh the view's contents when the view
 * state changes.
 *
 * @receiver the [AbstractSurfViewContext] for the current view DSL scope
 * @param block the update callback to register
 * @throws IllegalStateException if this view declared `onUpdate { }` before
 */
context(ctx: AbstractSurfViewContext<ViewRef>)
fun <ViewRef : AbstractSurfViewRef> onUpdate(
    block: context(ViewRef) (@InventoryFrameworkDSL Context).() -> Unit,
) {
    check(ctx.onUpdate == null) { declaredTwice("onUpdate") }

    ctx.onUpdate = block
}

/**
 * Registers a `containerDefaults` callback that is called during the container setup phase.
 *
 * The [block] is called with a [ViewContainerModificationContext] (for adding/removing
 * container components) and the [ViewRef] as context receivers.
 *
 * ```kotlin
 * surfView("My View") {
 *     containerDefaults {
 *         blockRow(5)  // block the bottom row
 *     }
 * }
 * ```
 *
 * @receiver the [AbstractSurfViewContext] for the current view DSL scope
 * @param block the container defaults callback to register
 * @throws IllegalStateException if this view declared `containerDefaults { }` before
 */
context(ctx: AbstractSurfViewContext<ViewRef>)
fun <ViewRef : AbstractSurfViewRef> containerDefaults(
    block: context(@InventoryFrameworkDSL ViewContainerModificationContext, ViewRef) () -> Unit,
) {
    check(ctx.containerDefaults == null) { declaredTwice("containerDefaults") }

    ctx.containerDefaults = block
}

/**
 * Modifies the [ViewContainer] of this view from within a lifecycle callback. This function is only
 * callable inside a [AbstractSurfViewRef] context (i.e. within lifecycle callbacks). It is a
 * type-safe forwarding wrapper that delegates to the internal `modifyContainer` method of
 * [AbstractSurfView].
 *
 */
context(ref: AbstractSurfViewRef)
fun Context.modifyContainer(
    block: context(ViewContainerModificationContext) () -> Unit,
) {
    when (val view = ref.getRegisteredView()) {
        is SurfViewDSLImpl -> view.modifyContainer0(this, block)
        is PaginatedSurfViewDSLImpl -> view.modifyContainer0(this, block)
        else -> error("Unknown view type: ${view::class}")
    }
}

/**
 * Configures the [SimpleViewSettings] for this simple (non-paginated) view.
 *
 * The [block] is applied to a [SimpleViewSettingsBuilder] which is then built and stored
 * in the [SurfViewContext].
 *
 * ```kotlin
 * surfView("My View") {
 *     settings {
 *         rows(ViewRows.FOUR)
 *         cancelAllInteractions()
 *     }
 * }
 * ```
 *
 * @receiver the [SurfViewContext] for the current view DSL scope
 * @param block configuration block applied to the [SimpleViewSettingsBuilder]
 * @throws IllegalStateException if this view declared its `settings { }` before
 */
context(ctx: SurfViewContext)
fun settings(block: @InventoryFrameworkDSL SimpleViewSettingsBuilder.() -> Unit) {
    ctx.declareSettings()
    ctx.settings = simpleViewSettings(block)
}

/**
 * Configures the [PaginatedViewSettings] for this paginated view.
 *
 * The [block] is applied to a [PaginatedViewSettingsBuilder] which is then built and stored
 * in the [PaginatedSurfViewContext].
 *
 * ```kotlin
 * paginatedSurfView("List View") {
 *     settings {
 *         paginationViewRows(PaginationViewRows.THREE)
 *         paginationButtonsAtBottom()
 *     }
 * }
 * ```
 *
 * @receiver the [PaginatedSurfViewContext] for the current view DSL scope
 * @param block configuration block applied to the [PaginatedViewSettingsBuilder]
 * @throws IllegalStateException if this view declared its `settings { }` before
 */
context(ctx: PaginatedSurfViewContext)
fun settings(block: @InventoryFrameworkDSL PaginatedViewSettingsBuilder.() -> Unit) {
    ctx.declareSettings()
    ctx.settings = paginatedViewSettings(block)
}

/**
 * Sets the layout character that marks pagination item slots.
 *
 * The character must match one used in the inventory layout pattern (set via
 * `onInit { layout { } }`). Slots marked with this character will be populated by the pagination
 * engine.
 *
 * ```kotlin
 * paginatedSurfView("List") {
 *     layoutTarget('I')
 *     onInit { layout { +"IIIIIIIII" } }
 * }
 * ```
 *
 * @receiver the [PaginatedSurfViewContext] for the current view DSL scope
 * @param target the single character identifying pagination item slots in the layout
 */
context(ctx: PaginatedSurfViewContext)
fun layoutTarget(target: Char) {
    ctx.layoutTarget = target
}

private fun declaredTwice(declaration: String) = "$declaration { } is declared twice in one view"
