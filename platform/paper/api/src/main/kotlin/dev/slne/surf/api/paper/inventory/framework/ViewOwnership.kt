package dev.slne.surf.api.paper.inventory.framework

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.surfBean
import me.devnatan.inventoryframework.View
import org.bukkit.plugin.Plugin

/**
 * Records which plugin registered each view, so that surf-api closes a plugin's open views before
 * the plugin is disabled.
 *
 * Only `View.register` and `View.unregister` call it.
 */
@InternalSurfApi
interface ViewOwnership {

    /**
     * Records [owner] as the plugin that registered [view].
     */
    fun record(view: View, owner: Plugin)

    /**
     * Drops the record of [view]. Does nothing for a view that has none.
     */
    fun forget(view: View)

    @InternalSurfApi
    companion object {
        @InternalSurfApi
        val instance by surfBean<ViewOwnership>()
    }
}
