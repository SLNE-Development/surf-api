@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.dialog.pagination

import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import dev.slne.surf.api.paper.dialog.base
import dev.slne.surf.api.paper.dialog.builder.actionButton
import dev.slne.surf.api.paper.dialog.composition.composableDialog
import dev.slne.surf.api.paper.dialog.dialog
import dev.slne.surf.api.paper.dialog.query.DialogQuery
import dev.slne.surf.api.paper.dialog.query.PageResult
import dev.slne.surf.api.paper.dialog.query.PageState
import dev.slne.surf.api.paper.dialog.type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.bukkit.entity.Player

/**
 * Shows [player] a dialog that lists the items of [query] one page at a time.
 *
 * Every state change (another page, a new search) renders and shows a new dialog. The page of a
 * given page number and search is fetched once and kept while it is among the most recently used
 * pages of the dialog; an older page is fetched again when it is requested.
 *
 * @param player the player the dialog is shown to
 * @param query fetches the page for the current [PageState]
 * @param titleBuilder builds the title from the current state and page
 * @param searchable whether the dialog carries a search field with search and reset buttons
 * @param itemLabel builds the label of the button of one item
 * @param onItemClick called with the player who pressed the button of an item; it opens whatever
 * the item leads to, so nothing is built before a button is pressed
 * @param scope runs the state updates the buttons trigger
 */
suspend fun <T> paginatedDialog(
    player: Player,
    query: DialogQuery<PageState, T>,
    titleBuilder: SurfComponentBuilder.(PageState, PageResult<T>) -> Unit = { _, result ->
        if (result.totalPages == 0) {
            text("Keine Ergebnisse")
        } else {
            text("Seite ${result.page} von ${result.totalPages}")
        }
    },
    searchable: Boolean = false,
    itemLabel: SurfComponentBuilder.(item: T) -> Unit,
    onItemClick: (player: Player, item: T) -> Unit,
    scope: CoroutineScope,
) {
    composableDialog(
        player = player,
        initialState = PageState(),
        scope = scope,
    ) {
        val state = state()
        val page = remember(state.page, state.search) {
            query.execute(state)
        }

        dialog {
            base {
                title {
                    titleBuilder(this, state, page)
                }

                if (searchable) {
                    input {
                        text("search") {
                            label {
                                text("Suche")
                            }

                            initial(state.search ?: "")
                        }
                    }
                }
            }

            type {
                multiAction {
                    columns(1)

                    for (item in page.items) {
                        action(
                            actionButton {
                                label {
                                    itemLabel(this, item)
                                }

                                action {
                                    playerCallback { clicker ->
                                        onItemClick(clicker, item)
                                    }
                                }
                            },
                        )
                    }

                    if (state.page > 1) {
                        action(
                            actionButton {
                                label {
                                    text("Zurück")
                                }

                                action {
                                    playerCallback {
                                        scope.launch {
                                            setState { copy(page = page.page - 1) }
                                        }
                                    }
                                }
                            },
                        )
                    }

                    if (state.page < page.totalPages) {
                        action(
                            actionButton {
                                label {
                                    text("Weiter")
                                }

                                action {
                                    playerCallback {
                                        scope.launch {
                                            setState { copy(page = page.page + 1) }
                                        }
                                    }
                                }
                            },
                        )
                    }

                    if (searchable) {
                        action(
                            actionButton {
                                label {
                                    text("Suche zurücksetzen")
                                }

                                action {
                                    playerCallback {
                                        scope.launch {
                                            setState { copy(search = null, page = 1) }
                                        }
                                    }
                                }
                            },
                        )

                        action(
                            actionButton {
                                label {
                                    text("Suchen")
                                }

                                action {
                                    customPlayerClick { response, _ ->
                                        val search = response.getText("search") ?: ""

                                        scope.launch {
                                            setState { copy(search = search, page = 1) }
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}