@file:Suppress("UnstableApiUsage")
@file:OptIn(NmsUseWithCaution::class)

package dev.slne.surf.api.paper.dialog.search

import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import dev.slne.surf.api.paper.dialog.base
import dev.slne.surf.api.paper.dialog.builder.DialogActionButtonBuilder
import dev.slne.surf.api.paper.dialog.builder.DialogBodyBuilder
import dev.slne.surf.api.paper.dialog.builder.DialogInputBuilder
import dev.slne.surf.api.paper.dialog.builder.SurfDialogDsl
import dev.slne.surf.api.paper.dialog.clearDialogs
import dev.slne.surf.api.paper.dialog.dialog
import dev.slne.surf.api.paper.dialog.type
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.DialogBase
import net.kyori.adventure.text.event.ClickCallback
import org.bukkit.entity.Player

/**
 * The label and tooltip of one of a search dialog's buttons.
 */
@SurfDialogDsl
class SearchDialogAction internal constructor(
    var label: SurfComponentBuilder.() -> Unit,
    var tooltip: SurfComponentBuilder.() -> Unit,
)

/**
 * The text field a search dialog collects its query in.
 *
 * @property key the key the query is reported back under
 * @property label the label shown next to the field
 * @property initialValue the query the field starts out with
 * @property inputModifier applied to the field last, for anything the other properties do not cover
 */
@SurfDialogDsl
class SearchInput internal constructor() {
    var key: String = "search"
    var label: SurfComponentBuilder.() -> Unit = {
        text("Suche")
    }
    var initialValue: String = ""
    var inputModifier: DialogInputBuilder.TextInputBuilder.() -> Unit = {}
}

/**
 * Builds a dialog that asks for a single query and hands it to [onSearch] or [onClose].
 *
 * The search button is the confirmation's `yes` button and the cancel button its `no` button. The
 * client runs the `no` button when the player dismisses the dialog with Escape, so Escape runs
 * [onClose] and never [onSearch].
 *
 * The dialog closes itself before either callback runs, so a callback is free to open an inventory
 * or another dialog straight away.
 *
 * Every viewer of one returned [Dialog] shares the use count and the lifetime of its callbacks
 * ([callbackOptions]). The default options allow unlimited uses, so a dialog that is cached and
 * shown again, or shown to several players, keeps working until the lifetime ends. Limited uses
 * count across all viewers: once they are spent the buttons do nothing, and a player who cannot
 * close the dialog with Escape ([canCloseWithEscape] is `false`) has no way out of it.
 *
 * ```
 * player.showDialog(
 *     searchDialog(
 *         title = { primary("Search a player...") },
 *         onSearch = { player, query -> showResults(player, query) },
 *         onClose = { player, _ -> showOverview(player) },
 *         searchInput = { initialValue = lastQuery },
 *     )
 * )
 * ```
 *
 * @param title the title shown above the dialog
 * @param externalTitle the title shown wherever the dialog is listed, defaulting to [title]
 * @param onSearch called with the query once the search button is pressed
 * @param onClose called with the query once the cancel button is pressed or the dialog is
 * dismissed with Escape
 * @param body anything shown above the search field
 * @param searchButton the button that runs the search
 * @param cancelButton the button that abandons the search
 * @param searchInput the text field the query is collected in
 * @param canCloseWithEscape whether the dialog can be dismissed without pressing a button
 * @param afterAction what the client does with the dialog once a button was pressed
 * @param callbackOptions the use count and lifetime of both buttons' callbacks
 */
fun searchDialog(
    title: SurfComponentBuilder.() -> Unit,
    externalTitle: SurfComponentBuilder.() -> Unit = title,
    onSearch: (player: Player, query: String) -> Unit,
    onClose: (player: Player, query: String) -> Unit,
    body: DialogBodyBuilder.() -> Unit = {},
    searchButton: SearchDialogAction.() -> Unit = {},
    cancelButton: SearchDialogAction.() -> Unit = {},
    searchInput: SearchInput.() -> Unit = {},
    canCloseWithEscape: Boolean = true,
    afterAction: DialogBase.DialogAfterAction = DialogBase.DialogAfterAction.NONE,
    callbackOptions: ClickCallback.Options = ClickCallback.Options.builder()
        .uses(ClickCallback.UNLIMITED_USES)
        .build(),
): Dialog {
    val queryInput = SearchInput().apply(searchInput)
    val searchAction = SearchDialogAction(
        label = { text("Suchen") },
        tooltip = { text("Klicke hier, um die Suche zu starten.") },
    ).apply(searchButton)
    val cancelAction = SearchDialogAction(
        label = { text("Abbrechen") },
        tooltip = { text("Klicke hier, um die Suche abzubrechen.") },
    ).apply(cancelButton)

    return dialog {
        base {
            title(title)
            externalTitle(externalTitle)
            this.canCloseWithEscape = canCloseWithEscape
            this.afterAction = afterAction

            body(body)

            input {
                text(queryInput.key) {
                    label(queryInput.label)
                    initial(queryInput.initialValue)

                    queryInput.inputModifier(this)
                }
            }
        }

        type {
            confirmation {
                yes {
                    queryButton(
                        appearance = searchAction,
                        inputKey = queryInput.key,
                        callbackOptions = callbackOptions,
                        onClick = onSearch,
                    )
                }

                no {
                    queryButton(
                        appearance = cancelAction,
                        inputKey = queryInput.key,
                        callbackOptions = callbackOptions,
                        onClick = onClose,
                    )
                }
            }
        }
    }
}

private fun DialogActionButtonBuilder.queryButton(
    appearance: SearchDialogAction,
    inputKey: String,
    callbackOptions: ClickCallback.Options,
    onClick: (player: Player, query: String) -> Unit,
) {
    label(appearance.label)
    tooltip(appearance.tooltip)

    action {
        customPlayerClick(callbackOptions) { response, player ->
            player.clearDialogs(false)

            onClick(player, response.getText(inputKey) ?: "")
        }
    }
}
