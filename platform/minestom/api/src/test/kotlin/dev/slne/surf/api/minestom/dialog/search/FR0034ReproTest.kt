package dev.slne.surf.api.minestom.dialog.search

import dev.slne.surf.api.minestom.dialog.callback.DialogCallbacks
import net.kyori.adventure.nbt.CompoundBinaryTag
import net.minestom.server.coordinate.Pos
import net.minestom.server.dialog.Dialog
import net.minestom.server.dialog.DialogAction
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * FR-0034: the vanilla client runs the confirmation's no button when the dialog is dismissed with
 * Escape, so Escape must run onClose and never onSearch.
 */
@EnvTest
class FR0034ReproTest {
    @Test
    fun `dismissing the dialog runs onClose and not onSearch`(env: Env) {
        val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)
        var searched: String? = null
        var closed: String? = null
        val dialog = searchDialog(
            title = { text("Search") },
            onSearch = { _, query -> searched = query },
            onClose = { _, query -> closed = query },
        )
        val confirmation = assertIs<Dialog.Confirmation>(dialog)

        // Vanilla's ConfirmationDialog#onCancel is the no button's action; DialogScreen sends it
        // with the typed input values when the player presses Escape.
        val escapeAction = assertIs<DialogAction.DynamicCustom>(confirmation.noButton().action())
        val inputValues = CompoundBinaryTag.builder().putString("search", "abc").build()
        assertTrue(DialogCallbacks.dispatch(player, escapeAction.key(), inputValues))

        assertNull(searched, "Escape ran onSearch with the typed query")
        assertEquals("abc", closed, "Escape did not run onClose")
    }
}
