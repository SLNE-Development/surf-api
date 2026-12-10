@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.dialog.search.searchDialog
import dev.slne.surf.api.spring.SpringComponent
import io.papermc.paper.dialog.Dialog
import kotlinx.coroutines.withContext
import org.bukkit.Server
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A search dialog that records which of its callbacks ran, as `search:<query>` and
 * `close:<query>`, in the order they ran.
 */
@SpringComponent
class Fr0034SearchDialog {

    val events = CopyOnWriteArrayList<String>()

    @Volatile
    private var latest: Dialog? = null

    /**
     * Builds a new search dialog and remembers it for [again].
     */
    fun fresh(): Dialog {
        val dialog = searchDialog(
            title = { text("Fr0034") },
            onSearch = { _, query -> events += "search:$query" },
            onClose = { _, query -> events += "close:$query" },
        )

        latest = dialog

        return dialog
    }

    /**
     * The dialog [fresh] built last, which a second show hands to the client unchanged.
     */
    fun again(): Dialog {
        return checkNotNull(latest) { "No search dialog was built yet" }
    }
}

/**
 * `fr0034-show <player> <fresh|again>`: shows the player a new search dialog, or the one built
 * last.
 */
@SpringComponent
class Fr0034ShowProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val search: Fr0034SearchDialog,
) : ProbeAction {

    override val name = "fr0034-show"

    override suspend fun run(arguments: List<String>): String {
        val (playerName, mode) = arguments
        val player = server.onlinePlayer(playerName)
        val dialog = if (mode == AGAIN) search.again() else search.fresh()

        withContext(dispatchers.entity(player)) { player.showDialog(dialog) }

        return "ok"
    }

    companion object {
        const val AGAIN = "again"
    }
}

/**
 * `fr0034-state`: the callbacks of the search dialog that ran, as `events=<event>|<event>...`.
 */
@SpringComponent
class Fr0034StateProbe(private val search: Fr0034SearchDialog) : ProbeAction {

    override val name = "fr0034-state"

    override suspend fun run(arguments: List<String>): String {
        return "events=${search.events.joinToString("|")}"
    }
}
