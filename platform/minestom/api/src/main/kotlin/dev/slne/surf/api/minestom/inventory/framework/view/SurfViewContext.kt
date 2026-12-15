package dev.slne.surf.api.minestom.inventory.framework.view

import dev.slne.surf.api.inventory.framework.view.InventoryFrameworkDSL
import dev.slne.surf.api.minestom.inventory.framework.view.container.dsl.ViewContainerModificationContext
import dev.slne.surf.api.minestom.inventory.framework.view.pagination.AbstractPaginatedSurfView
import dev.slne.surf.api.minestom.inventory.framework.view.settings.PaginatedViewSettings
import dev.slne.surf.api.minestom.inventory.framework.view.settings.SimpleViewSettings
import dev.slne.surf.api.minestom.inventory.framework.view.settings.SurfViewSettings
import dev.slne.surf.api.minestom.inventory.framework.view.state.StateRegistry
import me.devnatan.inventoryframework.ViewConfigBuilder
import me.devnatan.inventoryframework.component.MinestomItemComponentBuilder
import me.devnatan.inventoryframework.component.PaginationStateBuilder
import me.devnatan.inventoryframework.context.*

/**
 * Internal context object that accumulates the lifecycle callbacks and state registry for
 * a DSL-configured Surf view.
 *
 * An instance of this class is created by [surfView] or [paginatedSurfView] and acts as
 * a DSL receiver for the top-level `onInit`, `onOpen`, `onFirstRender`, `onClick`, `onClose`,
 * `onUpdate`, and `containerDefaults` DSL functions defined in `SurfViewLifecycleDsl.kt`.
 *
 * This class is not meant to be used directly — use the DSL builder functions instead.
 *
 * @param ViewRef the concrete view reference type (e.g. [SurfViewRef] or [PaginatedSurfViewRef])
 * @see surfView
 * @see paginatedSurfView
 * @see SurfViewRef
 * @see AbstractSurfViewRef
 */
@InventoryFrameworkDSL
abstract class AbstractSurfViewContext<ViewRef : AbstractSurfViewRef>
    @PublishedApi internal constructor() {
    internal val stateRegistry = StateRegistry()

    internal var onInit: (context(ViewRef) ViewConfigBuilder.() -> Unit)? = null

    internal var onUpdate: (context(ViewRef) Context.() -> Unit)? = null

    internal var onOpen: (context(ViewRef) OpenContext.() -> Unit)? = null

    internal var onFirstRender: (context(ViewRef) (RenderContext).() -> Unit)? = null

    internal var onClick: (context(ViewRef) SlotClickContext.() -> Unit)? = null

    internal var onClose: (context(ViewRef) CloseContext.() -> Unit)? = null

    internal var containerDefaults: (
        context(ViewContainerModificationContext, ViewRef) () -> Unit
    )? = null

    private val buttonCloseHandlers = ArrayList<(CloseContext) -> Unit>()

    private var isSettingsDeclared = false

    /**
     * Registers a close hook for a stateful button declared in this view's DSL block.
     *
     * Called by the button factories in
     * [ViewButtonDsl][dev.slne.surf.api.minestom.inventory.framework.view.button.statefulButton];
     * the hooks are fired by [fireButtonCloseHandlers].
     */
    internal fun registerButtonCloseHandler(handler: (CloseContext) -> Unit) {
        buttonCloseHandlers.add(handler)
    }

    /**
     * Marks the `settings { }` block of this view as declared.
     *
     * @throws IllegalStateException if the view declared its settings before
     */
    internal fun declareSettings() {
        check(!isSettingsDeclared) { "settings { } is declared twice in one view" }

        isSettingsDeclared = true
    }

    /**
     * Fires the close hooks of every stateful button declared in this view's DSL block, so that
     * buttons whose state differs from the one they started out with can persist it.
     *
     * Invoked by the view implementations after the view's own `onClose` callback ran and only if
     * that callback did not cancel the close.
     */
    internal fun fireButtonCloseHandlers(close: CloseContext) {
        for (handler in buttonCloseHandlers) {
            handler(close)
        }
    }
}

/**
 * Context object for a simple (non-paginated) Surf view.
 *
 * Holds the [SurfViewSettings] used to configure the view's layout and behaviour.
 * Created internally by [surfView] and populated by the `settings { }` DSL function.
 *
 * @see surfView
 * @see dev.slne.surf.api.minestom.inventory.framework.view.settings.SimpleViewSettings
 */
@InventoryFrameworkDSL
class SurfViewContext @PublishedApi internal constructor() :
    AbstractSurfViewContext<SurfViewRef>() {
    internal var settings: SurfViewSettings = SimpleViewSettings()
}

/**
 * Context object for a paginated Surf view.
 *
 * Extends [AbstractSurfViewContext] with pagination-specific fields:
 * - [layoutTarget]: the layout character that marks pagination slots (e.g. `'I'`)
 * - [paginationStateBuilder]: the factory that creates the [PaginationStateBuilder]
 * - [settings]: the [PaginatedViewSettings] controlling layout rows and button positions
 *
 * Created internally by [paginatedSurfView] and populated by the `settings`, `layoutTarget`,
 * and `pagination` DSL functions.
 *
 * @see paginatedSurfView
 * @see dev.slne.surf.api.minestom.inventory.framework.view.settings.PaginatedViewSettings
 */
@InventoryFrameworkDSL
class PaginatedSurfViewContext @PublishedApi internal constructor() :
    AbstractSurfViewContext<PaginatedSurfViewRef>() {
    internal var settings: PaginatedViewSettings = PaginatedViewSettings()

    internal var layoutTarget: Char? = null

    internal var paginationStateBuilder: ((
        AbstractPaginatedSurfView,
    ) -> PaginationStateBuilder<Context, MinestomItemComponentBuilder, *>)? = null

    /**
     * Returns the registered layout target character.
     *
     * @throws IllegalStateException if no layout target has been configured via [layoutTarget]
     */
    internal fun getRegisteredLayoutTarget(): Char {
        check(layoutTarget != null) {
            "Missing layout target for paginated view. " +
                "Please specify a layout target using the 'layoutTarget' function in the view configuration."
        }

        return layoutTarget!!
    }

    /**
     * Returns the registered pagination state builder factory.
     *
     * @throws IllegalStateException if no pagination has been configured via
     * [pagination][dev.slne.surf.api.minestom.inventory.framework.view.pagination.pagination]
     */
    internal fun getRegisteredPaginationStateBuilder(): (
        AbstractPaginatedSurfView,
    ) -> PaginationStateBuilder<Context, MinestomItemComponentBuilder, *> {
        check(paginationStateBuilder != null) {
            "Missing pagination configuration for paginated view. " +
                "Please specify pagination using one of the pagination functions (pagination, computedPagination, etc.) in the view configuration."
        }

        return paginationStateBuilder!!
    }
}
