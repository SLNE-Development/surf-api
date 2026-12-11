package dev.slne.surf.api.minestom.dialog.search

import dev.slne.surf.api.minestom.dialog.callback.DialogCallbackOptions
import dev.slne.surf.api.minestom.dialog.callback.DialogCallbacks
import net.kyori.adventure.nbt.CompoundBinaryTag
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import net.minestom.server.coordinate.Pos
import net.minestom.server.dialog.*
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Test
import kotlin.test.*

@EnvTest
class SearchDialogTest {

    @Test
    fun `a search dialog asks for a single query`() {
        val dialog = searchDialog(
            title = { text("Search") },
            onSearch = { _, _ -> },
            onClose = { _, _ -> },
            searchInput = { initialValue = "red" },
        )

        val confirmation = assertIs<Dialog.Confirmation>(dialog)
        val input = assertIs<DialogInput.Text>(confirmation.metadata().inputs().single())

        assertEquals("search", input.key())
        assertEquals("red", input.initial())
    }

    @Test
    fun `a search dialog keeps its title and body`() {
        val dialog = searchDialog(
            title = { text("Search") },
            onSearch = { _, _ -> },
            onClose = { _, _ -> },
            body = { plainMessage(Component.text("Who are you looking for?")) },
            searchInput = { },
        )

        assertEquals("Search", plain(dialog.metadata().title()))
        assertEquals(
            listOf(DialogBody.PlainMessage(Component.text("Who are you looking for?"), 200)),
            dialog.metadata().body(),
        )
    }

    private fun plain(component: Component) = PlainTextComponentSerializer.plainText().serialize(
        component,
    )

    @Test
    fun `a search dialog can be dismissed with Escape and stays open after a button press`() {
        val dialog = searchDialog(
            title = { text("Search") },
            onSearch = { _, _ -> },
            onClose = { _, _ -> },
            searchInput = { },
        )

        assertTrue(dialog.metadata().canCloseWithEscape())
        assertEquals(DialogAfterAction.NONE, dialog.metadata().afterAction())
    }

    @Test
    fun `a dialog that is shown again runs the search every time`(env: Env) {
        val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)
        var searches = 0
        val dialog = searchDialog(
            title = { text("Search") },
            onSearch = { _, _ -> searches++ },
            onClose = { _, _ -> },
        )
        val confirmation = assertIs<Dialog.Confirmation>(dialog)
        val searchAction = assertIs<DialogAction.DynamicCustom>(confirmation.yesButton().action())

        val values = CompoundBinaryTag.empty()

        repeat(2) {
            assertTrue(DialogCallbacks.dispatch(player, searchAction.key(), values))
        }

        assertEquals(2, searches)
    }

    @Test
    fun `the callback options limit the uses of both buttons`(env: Env) {
        val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)
        val dialog = searchDialog(
            title = { text("Search") },
            onSearch = { _, _ -> },
            onClose = { _, _ -> },
            callbackOptions = DialogCallbackOptions(uses = 1),
        )
        val confirmation = assertIs<Dialog.Confirmation>(dialog)
        val searchAction = assertIs<DialogAction.DynamicCustom>(confirmation.yesButton().action())
        val cancelAction = assertIs<DialogAction.DynamicCustom>(confirmation.noButton().action())
        val values = CompoundBinaryTag.empty()

        assertTrue(DialogCallbacks.dispatch(player, searchAction.key(), values))
        assertFalse(DialogCallbacks.dispatch(player, searchAction.key(), values))
        assertTrue(DialogCallbacks.dispatch(player, cancelAction.key(), values))
        assertFalse(DialogCallbacks.dispatch(player, cancelAction.key(), values))
    }

    @Test
    fun `the buttons keep the labels and tooltips they were given`() {
        val dialog = searchDialog(
            title = { text("Search") },
            onSearch = { _, _ -> },
            onClose = { _, _ -> },
            searchButton = { tooltip = { text("Go") } },
            cancelButton = { label = { text("Back") } },
        )
        val confirmation = assertIs<Dialog.Confirmation>(dialog)

        assertEquals("Suchen", plain(confirmation.yesButton().label()))
        assertEquals("Go", plain(assertNotNull(confirmation.yesButton().tooltip())))
        assertEquals("Back", plain(confirmation.noButton().label()))
        assertEquals(
            "Klicke hier, um die Suche abzubrechen.",
            plain(assertNotNull(confirmation.noButton().tooltip())),
        )
    }

    @Test
    fun `the query is collected under the key it was asked for`() {
        val dialog = searchDialog(
            title = { text("Search") },
            onSearch = { _, _ -> },
            onClose = { _, _ -> },
            searchInput = {
                key = "player"
                inputModifier = { maxLength(16) }
            },
        )

        val input = assertIs<DialogInput.Text>(dialog.metadata().inputs().single())

        assertEquals("player", input.key())
        assertEquals(16, input.maxLength())
    }
}
