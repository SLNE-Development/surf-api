@file:JvmName("InventoryFrameworkExtensions")

package dev.slne.surf.api.paper.inventory.framework

import dev.slne.surf.api.inventory.framework.internal.ViewRegistrationRules
import dev.slne.surf.api.inventory.framework.view.InventoryFrameworkDSL
import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import dev.slne.surf.api.paper.builder.buildItem
import dev.slne.surf.api.paper.builder.displayName
import me.devnatan.inventoryframework.View
import me.devnatan.inventoryframework.ViewConfigBuilder
import me.devnatan.inventoryframework.context.OpenContext
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin

/**
 * Registers this [View] with the active [ViewFrame].
 *
 * The frame finds a view by its class: one registered instance per class; vary content through
 * `open(player, data)`.
 *
 * Register in `SurfLifecycle.onLoad`. The frame initialises its views once, when surf-api enables,
 * and cannot initialise a view that arrives later, so a registration after that point fails.
 *
 * ```kotlin
 * class MyView : View() { ... }
 *
 * override suspend fun onLoad() {
 *     MyView().register()
 * }
 * ```
 *
 * The plugin that provides the view's class owns the view. When that plugin is disabled, its open
 * views close and unregister first, so their `onClose` hooks run while the plugin's coroutine scope
 * and beans are still alive.
 *
 * The check and the registration run under the frame's monitor, so concurrent `register()` calls
 * cannot register two instances of one class.
 *
 * @receiver the [View] to register
 * @throws IllegalStateException if surf-api enabled already, or a view of this class is registered
 * @throws IllegalArgumentException if no plugin provides the view's class
 * @see unregister
 */
fun View.register() {
    val frame = ViewFrameAccessor.viewFrame
    val owner = JavaPlugin.getProvidingPlugin(javaClass)

    synchronized(frame) {
        ViewRegistrationRules.checkRegistrable(
            view = this,
            isFrameRegistered = frame.isRegistered,
            findRegisteredByType = frame::getRegisteredViewByType,
        )
        frame.with(this)
        ViewOwnership.instance.record(this, owner)
    }
}

/**
 * Unregisters this [View] from the active [ViewFrame].
 *
 * After unregistration the view can no longer be opened for players and any
 * currently open instances may be closed by the framework.
 *
 * @receiver the [View] to unregister
 * @see register
 */
fun View.unregister() {
    ViewFrameAccessor.viewFrame.remove(this)
    ViewOwnership.instance.forget(this)
}

/**
 * Opens this [View] for the given [player] without any initial data.
 *
 * The player gets a session of their own. To open the view for several players, call this once per
 * player.
 *
 * ```kotlin
 * myView.open(player)
 * ```
 *
 * @receiver the [View] to open
 * @param player the [Player] who should see the view
 * @see open
 */
fun View.open(player: Player) {
    ViewFrameAccessor.viewFrame.open(javaClass, player)
}

/**
 * Opens this [View] for the given [player] with arbitrary initial [data].
 *
 * The [data] is passed as the view's initial state and can be retrieved inside
 * lifecycle callbacks via the `OpenContext`.
 *
 * ```kotlin
 * myView.open(player, myProfileObject)
 * ```
 *
 * @receiver the [View] to open
 * @param player the [Player] who should see the view
 * @param data arbitrary data to associate with the view session
 * @see open
 */
fun View.open(player: Player, data: Any) {
    ViewFrameAccessor.viewFrame.open(javaClass, player, data)
}

/**
 * Configures the title of this [ViewConfigBuilder] using a [SurfComponentBuilder] DSL block.
 *
 * ```kotlin
 * override fun onInit(config: ViewConfigBuilder) {
 *     config.titleBuilder {
 *         text("My View")
 *         color(NamedTextColor.GOLD)
 *     }
 * }
 * ```
 *
 * @receiver the [ViewConfigBuilder] whose title is being set
 * @param title DSL block used to construct the title [Component]
 * @return this [ViewConfigBuilder] for chaining
 */
inline fun ViewConfigBuilder.titleBuilder(
    title: @InventoryFrameworkDSL SurfComponentBuilder.() -> Unit,
): ViewConfigBuilder {
    return this.title(SurfComponentBuilder(title))
}

/**
 * Modifies the [ViewConfigBuilder] of this [OpenContext] using a DSL block.
 *
 * This is a convenience wrapper around [OpenContext.modifyConfig] that applies
 * the [modifier] block directly on the returned builder.
 *
 * ```kotlin
 * onOpen { open ->
 *     open.modifyConfig {
 *         titleBuilder { text("Dynamic Title") }
 *     }
 * }
 * ```
 *
 * @receiver the [OpenContext] whose config is being modified
 * @param modifier DSL block applied to the [ViewConfigBuilder]
 */
inline fun OpenContext.modifyConfig(
    modifier: @InventoryFrameworkDSL ViewConfigBuilder.() -> Unit,
): ViewConfigBuilder {
    return this.modifyConfig().apply(modifier)
}

/**
 * Builds a neutral outline item for this [View], typically used as a UI border or filler slot.
 *
 * The returned item is a gray stained glass pane with an empty display name so it does not
 * distract from interactive elements in the inventory.
 */
val View.outlineItem
    get() = buildItem(Material.GRAY_STAINED_GLASS_PANE) {
        displayName(Component.empty())
    }