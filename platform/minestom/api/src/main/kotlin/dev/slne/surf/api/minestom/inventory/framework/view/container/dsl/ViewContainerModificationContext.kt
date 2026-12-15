package dev.slne.surf.api.minestom.inventory.framework.view.container.dsl

import dev.slne.surf.api.minestom.inventory.framework.view.container.ViewContainer
import dev.slne.surf.api.minestom.inventory.framework.view.settings.SurfViewSettings

/**
 * DSL context that exposes the [ViewContainer] modification API.
 *
 * An instance of this class is passed as a context receiver to every block that modifies
 * the view's container (e.g. `modifyContainer { }`, `containerDefaults { }`). All top-level
 * functions in `ViewContainerDSL.kt` use this as their context receiver to delegate to the
 * underlying [ViewContainer].
 *
 * The context carries the [SurfViewSettings] of the view that owns the container, so the
 * settings-aware helpers such as [header] and [rowText] work in an
 * [AbstractSurfView][dev.slne.surf.api.minestom.inventory.framework.view.AbstractSurfView] subclass
 * as well as in the DSL.
 *
 * @see addChild
 * @see removeChild
 * @see blockCell
 */
class ViewContainerModificationContext internal constructor(
    internal val container: ViewContainer,
    internal val settings: SurfViewSettings,
)
