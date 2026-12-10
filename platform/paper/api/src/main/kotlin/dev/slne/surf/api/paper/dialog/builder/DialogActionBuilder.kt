@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.dialog.builder

import dev.slne.surf.api.messages.adventure.sendText
import dev.slne.surf.api.paper.dialog.dialog
import io.papermc.paper.dialog.DialogResponseView
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.dialog.DialogLike
import net.kyori.adventure.key.Key
import net.kyori.adventure.nbt.CompoundBinaryTag
import net.kyori.adventure.nbt.TagStringIO
import net.kyori.adventure.nbt.api.BinaryTagHolder
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.event.ClickEvent
import org.bukkit.entity.Player
import java.net.URL

@SurfDialogDsl
class DialogActionBuilder {

    private var action: DialogAction? = null

    fun staticAction(clickEvent: ClickEvent<*>) {
        action = DialogAction.staticAction(clickEvent)
    }

    fun showDialog(dialog: DialogLike) {
        staticAction(ClickEvent.showDialog(dialog))
    }

    fun showDialog(builder: @SurfDialogDsl DialogRegistryEntry.Builder.() -> Unit) {
        showDialog(dialog(builder))
    }

    fun copyToClipboard(text: String) {
        staticAction(ClickEvent.copyToClipboard(text))
    }

    fun openUrl(url: String) {
        staticAction(ClickEvent.openUrl(url))
    }

    fun openUrl(url: URL) {
        staticAction(ClickEvent.openUrl(url))
    }

    fun suggestCommand(command: String) {
        staticAction(ClickEvent.suggestCommand(command))
    }

    /**
     * Runs [callback] when the button is pressed.
     *
     * @param options the use count and lifetime of the callback, which the viewers of one dialog
     * share
     */
    fun callback(
        options: ClickCallback.Options = ClickCallback.Options.builder().build(),
        callback: ClickCallback<Audience>,
    ) {
        staticAction(ClickEvent.callback(callback, options))
    }

    /**
     * Runs [callback] when a player presses the button; any other audience is told that only
     * players can use the action.
     *
     * @param options the use count and lifetime of the callback, which the viewers of one dialog
     * share
     */
    fun playerCallback(
        options: ClickCallback.Options = ClickCallback.Options.builder().build(),
        callback: ClickCallback<Player>,
    ) {
        callback(
            options = options,
            callback = ClickCallback.widen(callback, Player::class.java) { other ->
                other.sendText {
                    appendErrorPrefix()
                    error("Only players can use this action!")
                }
            },
        )
    }

    fun commandTemplate(template: String) {
        action = DialogAction.commandTemplate(template)
    }

    fun customClick(id: Key, additions: BinaryTagHolder? = null) {
        action = DialogAction.customClick(id, additions)
    }

    fun customClick(
        id: Key,
        additions: CompoundBinaryTag.Builder.() -> Unit,
    ) {
        val additionsTag = CompoundBinaryTag.builder().apply(additions).build()
        val holder = BinaryTagHolder.binaryTagHolder(
            TagStringIO.tagStringIO().asString(additionsTag),
        )

        action = DialogAction.customClick(id, holder)
    }

    fun customClick(
        options: ClickCallback.Options = ClickCallback.Options.builder().build(),
        callback: DialogActionCallback,
    ) {
        action = DialogAction.customClick(callback, options)
    }

    fun customPlayerClick(
        options: ClickCallback.Options = ClickCallback.Options.builder().build(),
        callback: (response: DialogResponseView, player: Player) -> Unit,
    ) {
        customClick(
            options,
        ) { response, audience ->
            if (audience !is Player) {
                audience.sendText {
                    appendErrorPrefix()
                    error("Only players can use this action!")
                }
            } else {
                callback(response, audience)
            }
        }
    }

    internal fun build(): DialogAction {
        val action = action
        require(action != null) { "DialogAction must be built" }

        return action
    }
}

fun dialogAction(block: DialogActionBuilder.() -> Unit): DialogAction {
    return DialogActionBuilder().apply(block).build()
}