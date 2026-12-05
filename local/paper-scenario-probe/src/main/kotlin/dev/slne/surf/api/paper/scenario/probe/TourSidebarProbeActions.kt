package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.sidebar.SurfViewerSidebar
import dev.slne.surf.api.paper.sidebar.sidebar
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import org.bukkit.Server
import org.bukkit.plugin.Plugin
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * The sidebars the tour probe created, by id, with the text of their shared line.
 */
@SpringComponent
class TourSidebars {

    private val sidebars = ConcurrentHashMap<UUID, TourSidebar>()

    fun add(sidebar: TourSidebar): String {
        val id = UUID.randomUUID()
        sidebars[id] = sidebar

        return id.toString()
    }

    operator fun get(id: String): TourSidebar {
        return sidebars[UUID.fromString(id)] ?: throw IllegalArgumentException("no sidebar $id")
    }

    class TourSidebar(val sidebar: SurfViewerSidebar, val sharedLine: AtomicReference<String>)
}

/**
 * `sidebar-create <player> <title> <line>`: shows the player a sidebar with the title, the shared
 * line `line` and a static line, and replies with its id.
 */
@SpringComponent
class SidebarCreateProbe(
    private val server: Server,
    private val plugin: Plugin,
    private val dispatchers: PaperDispatchers,
    private val sidebars: TourSidebars,
) : ProbeAction {

    override val name = "sidebar-create"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val (playerName, sidebarTitle, lineText) = arguments
            val player = server.onlinePlayer(playerName)
            val sharedText = AtomicReference(lineText)
            val created = sidebar(plugin) {
                title(Component.text(sidebarTitle))
                sharedLine { Component.text(sharedText.get()) }
                line(Component.text(STATIC_LINE))
            }

            withContext(dispatchers.entity(player)) {
                created.addViewer(player)
            }

            sidebars.add(TourSidebars.TourSidebar(created, sharedText))
        }
    }

    companion object {
        const val STATIC_LINE = "tour-static"
    }
}

/**
 * `sidebar-set-line <sidebar id> <line>`: changes the shared line and requests an update, from
 * the thread the command runs on.
 */
@SpringComponent
class SidebarSetLineProbe(private val sidebars: TourSidebars) : ProbeAction {

    override val name = "sidebar-set-line"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val (id, line) = arguments
            val tourSidebar = sidebars[id]

            tourSidebar.sharedLine.set(line)
            tourSidebar.sidebar.update()

            "ok"
        }
    }
}

/**
 * `sidebar-close <sidebar id>`: closes the sidebar, from the thread the command runs on, and
 * replies whether it reports itself closed.
 */
@SpringComponent
class SidebarCloseProbe(private val sidebars: TourSidebars) : ProbeAction {

    override val name = "sidebar-close"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val tourSidebar = sidebars[arguments.single()]

            tourSidebar.sidebar.close()

            tourSidebar.sidebar.isClosed.toString()
        }
    }
}
