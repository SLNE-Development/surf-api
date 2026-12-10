package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.inventory.framework.view.settings.PaginationEmptyRows
import dev.slne.surf.api.inventory.framework.view.settings.PaginationViewRows
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.inventory.framework.dsl.withItem
import dev.slne.surf.api.paper.inventory.framework.open
import dev.slne.surf.api.paper.inventory.framework.register
import dev.slne.surf.api.paper.inventory.framework.view.layoutTarget
import dev.slne.surf.api.paper.inventory.framework.view.paginatedSurfView
import dev.slne.surf.api.paper.inventory.framework.view.pagination.pagination
import dev.slne.surf.api.paper.inventory.framework.view.settings
import dev.slne.surf.api.spring.SpringComponent
import dev.slne.surf.api.spring.SurfLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import me.devnatan.inventoryframework.View
import org.bukkit.Server
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemType
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A paginated view that takes its pages from `suspendSource(scope)` on the plugin's scope, which
 * runs off the server threads, and records for each rendered element whether the rendering thread
 * owns the viewer.
 */
@SpringComponent
class Fr0047PaginationView(
    private val scope: CoroutineScope,
    private val server: Server,
) : SurfLifecycle {

    val renders = CopyOnWriteArrayList<String>()

    private lateinit var view: View

    override suspend fun onLoad() {
        view = paginatedSurfView("Fr0047") {
            settings {
                paginationViewRows(PaginationViewRows.THREE)
                paginationEmptyRows(PaginationEmptyRows.ONE)
                paginationButtonsAtBottom()
            }

            layoutTarget('I')

            pagination<String> {
                suspendSource(scope) {
                    delay(SOURCE_DELAY_MILLIS)

                    listOf("a", "b", "c")
                }

                elementFactory { context, builder, _, _ ->
                    val player = context.player
                    val isOwner = server.isOwnedByCurrentRegion(player)
                    val thread = Thread.currentThread().name.replace(' ', '_')

                    renders += "owned=$isOwner,thread=$thread"
                    builder.withItem(ItemType.PAPER) {}
                }
            }
        }

        view.register()
    }

    fun show(player: Player) {
        view.open(player)
    }

    private companion object {
        const val SOURCE_DELAY_MILLIS = 50L
    }
}

/**
 * `fr0047-open <player>`: opens the paginated view for the player.
 */
@SpringComponent
class Fr0047OpenProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val view: Fr0047PaginationView,
) : ProbeAction {

    override val name = "fr0047-open"

    override suspend fun run(arguments: List<String>): String {
        val player = server.onlinePlayer(arguments.single())

        withContext(dispatchers.entity(player)) { view.show(player) }

        return "ok"
    }
}

/**
 * `fr0047-state`: how many elements the paginated view rendered and what each render saw, as
 * `renders=<n> <owned=<boolean>,thread=<name> ...>`.
 */
@SpringComponent
class Fr0047StateProbe(private val view: Fr0047PaginationView) : ProbeAction {

    override val name = "fr0047-state"

    override suspend fun run(arguments: List<String>): String {
        val renders = view.renders.toList()

        return "renders=${renders.size} ${renders.joinToString(" ")}".trim()
    }
}
