package dev.slne.surf.api.paper.server.packet.lore

import com.google.common.collect.MapMaker
import dev.slne.surf.api.paper.event.BukkitListener
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.PacketLoreRegistry
import dev.slne.surf.api.paper.server.spring.PluginProxy
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.event.server.PluginEnableEvent
import org.bukkit.plugin.Plugin
import java.util.*

/**
 * Binds packet lore registrations to the plugin that owns them.
 *
 * A plugin's registrations are removed when the plugin is closed, by its [PluginDisableEvent] or
 * by [close] from the runtime that drives the plugin's lifecycle, which also covers a plugin that
 * never enabled and so never receives the event. A closed plugin cannot register again until its
 * [PluginEnableEvent]. Owners are compared by identity, because `PluginBase` equality is by name
 * and a reloaded plugin must not inherit the state of its predecessor. The [Plugin] proxy of a
 * bootstrap context counts as the instance it forwards to.
 *
 * Closing and registering exclude each other, so a registration either completes before the close
 * and is removed by it, or is refused.
 */
@NmsUseWithCaution
@BukkitListener
internal class PacketLoreOwnership(
    private val registry: PacketLoreRegistry,
) : Listener {
    private val lock = Any()
    private val closedPlugins: MutableSet<Plugin> = Collections.newSetFromMap(
        MapMaker().weakKeys().makeMap(),
    )

    /**
     * Runs [registration] against the registry on behalf of [plugin].
     *
     * @throws IllegalStateException if [plugin] is closed
     */
    fun register(plugin: Plugin, registration: (PacketLoreRegistry) -> Unit) {
        val owner = (plugin as? PluginProxy)?.instanceOrNull() ?: plugin

        synchronized(lock) {
            check(owner !in closedPlugins) { "Plugin ${plugin.name} is disabled" }

            registration(registry)
        }
    }

    /**
     * Removes every registration of [plugin] and refuses new ones until the plugin enables.
     */
    fun close(plugin: Plugin) {
        synchronized(lock) {
            closedPlugins.add(plugin)
            registry.unregister(plugin)
        }
    }

    @EventHandler
    fun onPluginEnable(event: PluginEnableEvent) {
        synchronized(lock) {
            closedPlugins.remove(event.plugin)
        }
    }

    @EventHandler
    fun onPluginDisable(event: PluginDisableEvent) {
        close(event.plugin)
    }
}
