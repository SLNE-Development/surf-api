@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.dialog.base
import dev.slne.surf.api.paper.dialog.dialog
import dev.slne.surf.api.paper.dialog.type
import dev.slne.surf.api.spring.SpringComponent
import io.papermc.paper.dialog.Dialog
import kotlinx.coroutines.withContext
import org.bukkit.Server

/**
 * `dialog-show <player> <kind>`: builds a dialog of the kind `notice`, `confirmation`,
 * `multi-action` or `server-links` with surf-api's dialog builders and shows it to the player.
 * Every dialog has the title [titleOf] and one plain message body.
 */
@SpringComponent
class DialogShowProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "dialog-show"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val (playerName, kind) = arguments
            val player = server.onlinePlayer(playerName)
            val built = build(kind)

            withContext(dispatchers.entity(player)) {
                player.showDialog(built)
            }

            "ok"
        }
    }

    private fun build(kind: String): Dialog {
        return dialog {
            base {
                title { text(titleOf(kind)) }
                body { plainMessage { text("$kind body") } }
            }
            type {
                when (kind) {
                    "notice" -> notice()
                    "confirmation" -> confirmation {
                        yes { label { text("Yes") } }
                        no { label { text("No") } }
                    }

                    "multi-action" -> multiAction {
                        action { label { text("First") } }
                        action { label { text("Second") } }
                    }

                    "server-links" -> serverLinks { }
                    else -> throw IllegalArgumentException("no dialog kind $kind")
                }
            }
        }
    }

    companion object {

        /**
         * The title the dialog of [kind] shows.
         */
        fun titleOf(kind: String): String = "tour-dialog-$kind"
    }
}
