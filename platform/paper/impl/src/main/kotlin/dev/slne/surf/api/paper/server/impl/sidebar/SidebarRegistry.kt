package dev.slne.surf.api.paper.server.impl.sidebar

import dev.slne.surf.api.paper.event.BukkitListener
import dev.slne.surf.api.spring.SurfLifecycle
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.event.server.PluginEnableEvent
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks the open sidebars, passes player joins and quits to them, and closes a plugin's sidebars
 * when the plugin is disabled and every remaining one when surf-api is disabled.
 *
 * A sidebar may be registered in any phase of its owner: it activates at once when the owner is
 * enabled and on the owner's [PluginEnableEvent] otherwise.
 *
 * The registry also arbitrates the single sidebar slot of each player between the viewer sessions
 * that show them a sidebar: the session claimed last holds the slot, and the one below it takes
 * the slot back when the session above is released.
 */
@BukkitListener
class SidebarRegistry : Listener, SurfLifecycle {
    private val sidebars = ConcurrentHashMap.newKeySet<SurfSidebarImpl>()

    private val slotLock = Any()
    private val slotStacks = HashMap<UUID, ArrayList<SidebarSlotHolder>>()

    /**
     * Tracks [sidebar] and activates it if its owner is enabled.
     */
    fun <T : SurfSidebarImpl> register(sidebar: T): T {
        sidebars.add(sidebar)

        if (sidebar.plugin.isEnabled) {
            sidebar.activate()
        }

        return sidebar
    }

    fun remove(sidebar: SurfSidebarImpl) {
        sidebars.remove(sidebar)
    }

    /**
     * Makes [holder] the holder of the sidebar slot of [playerUuid]; the previous holder moves to
     * the background.
     */
    internal fun claimSlot(playerUuid: UUID, holder: SidebarSlotHolder) {
        synchronized(slotLock) {
            val stack = slotStacks.getOrPut(playerUuid) { ArrayList() }

            stack.lastOrNull()?.moveToBackground()
            stack.add(holder)
        }
    }

    /**
     * Removes [holder] from the sidebar slot stack of [playerUuid]. If it held the slot, the
     * holder below it takes the slot back. Does nothing for a holder that is not on the stack.
     */
    internal fun releaseSlot(playerUuid: UUID, holder: SidebarSlotHolder) {
        synchronized(slotLock) {
            val stack = slotStacks[playerUuid] ?: return
            val heldSlot = stack.lastOrNull() === holder

            stack.remove(holder)

            if (stack.isEmpty()) {
                slotStacks.remove(playerUuid)
            } else if (heldSlot) {
                stack.last().moveToForeground()
            }
        }
    }

    override suspend fun onDisable() {
        for (sidebar in sidebars.toList()) {
            sidebar.close()
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPlayerJoin(event: PlayerJoinEvent) {
        for (sidebar in sidebars) {
            sidebar.onPlayerJoin(event.player)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPlayerQuit(event: PlayerQuitEvent) {
        for (sidebar in sidebars) {
            sidebar.onPlayerQuit(event.player)
        }
    }

    @EventHandler
    fun onPluginEnable(event: PluginEnableEvent) {
        val pluginSidebars = sidebars.filter { it.plugin === event.plugin }
        for (sidebar in pluginSidebars) {
            sidebar.activate()
        }
    }

    @EventHandler
    fun onPluginDisable(event: PluginDisableEvent) {
        val pluginSidebars = sidebars.filter { it.plugin === event.plugin }
        for (sidebar in pluginSidebars) {
            sidebar.close()
        }
    }
}

/**
 * A viewer session that can hold the sidebar slot of its player.
 *
 * A holder starts in the foreground. Calls may come from any thread.
 */
internal interface SidebarSlotHolder {

    /**
     * Shows the holder's sidebar in the slot again, replacing what the slot shows.
     */
    fun moveToForeground()

    /**
     * Keeps the holder's sidebar out of the slot until [moveToForeground].
     */
    fun moveToBackground()
}
