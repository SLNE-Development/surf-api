package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.inventory.framework.dsl.slot
import dev.slne.surf.api.paper.inventory.framework.open
import dev.slne.surf.api.paper.inventory.framework.register
import dev.slne.surf.api.paper.inventory.framework.view.button.button
import dev.slne.surf.api.paper.inventory.framework.view.button.toggleButton
import dev.slne.surf.api.paper.inventory.framework.view.onFirstRender
import dev.slne.surf.api.paper.inventory.framework.view.surfView
import dev.slne.surf.api.spring.SpringComponent
import dev.slne.surf.api.spring.SurfLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.bukkit.Server
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemType
import org.bukkit.plugin.Plugin

/**
 * A settings view with one toggle button whose `onCloseChanged` hook persists what the player set,
 * as the hook's documentation recommends. The hook journals whether the probe is still enabled and
 * its coroutine scope still active when the hook runs, and the probe journals its own disable
 * phase.
 *
 * The journal line is also written once while the view registers, so every class the hook needs
 * is loaded before the probe is disabled.
 */
@SpringComponent
class Fr0045SettingsView(
    private val plugin: Plugin,
    private val scope: CoroutineScope,
    private val journal: ReproJournal,
) : SurfLifecycle {

    private val view = surfView("Fr0045") {
        val toggle = toggleButton(initial = false) {
            whenOn { item(ItemType.LIME_DYE) }
            whenOff { item(ItemType.GRAY_DYE) }

            onCloseChanged { _, current -> journal.write(describe("closeChanged", current)) }
        }

        onFirstRender {
            slot(1, 1) { button(toggle) }
        }
    }

    override suspend fun onLoad() {
        journal.write(describe("registered", current = false))
        view.register()
    }

    override suspend fun onDisable() {
        journal.write("disable")
    }

    fun show(player: Player) {
        view.open(player)
    }

    private fun describe(event: String, current: Boolean): String {
        return "$event value=$current pluginEnabled=${plugin.isEnabled} " +
            "scopeActive=${scope.isActive}"
    }
}

/**
 * `fr0045-open <player>`: opens the settings view for the player.
 */
@SpringComponent
class Fr0045OpenProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val view: Fr0045SettingsView,
) : ProbeAction {

    override val name = "fr0045-open"

    override suspend fun run(arguments: List<String>): String {
        val player = server.onlinePlayer(arguments.single())

        withContext(dispatchers.entity(player)) { view.show(player) }

        return "ok"
    }
}

/**
 * `top-slot <player> <slot>`: the item in a slot of the inventory the player has open, as
 * `MATERIAL:amount`, or `AIR`.
 */
@SpringComponent
class TopSlotProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "top-slot"

    override suspend fun run(arguments: List<String>): String {
        val (playerName, slot) = arguments
        val player = server.onlinePlayer(playerName)

        return withContext(dispatchers.entity(player)) {
            player.openInventory.topInventory.getItem(slot.toInt())?.describe() ?: "AIR"
        }
    }
}
