package dev.slne.surf.api.minestom.dialog.builder

import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import net.kyori.adventure.text.Component
import net.minestom.server.dialog.DialogAfterAction
import net.minestom.server.dialog.DialogBody
import net.minestom.server.dialog.DialogInput
import net.minestom.server.dialog.DialogMetadata

/**
 * Builds everything a dialog shows regardless of its type: its title, body and inputs.
 */
@SurfDialogDsl
class DialogBaseBuilder {
    var title: Component? = null
    var externalTitle: Component? = null
    var canCloseWithEscape: Boolean = true
    var pause: Boolean = false
    var afterAction: DialogAfterAction = DialogAfterAction.CLOSE
    private val bodies = ArrayList<DialogBody>()
    private val inputs = ArrayList<DialogInput>()

    fun title(title: Component) {
        this.title = title
    }

    fun title(block: SurfComponentBuilder.() -> Unit) {
        title(SurfComponentBuilder(block))
    }

    fun externalTitle(externalTitle: Component) {
        this.externalTitle = externalTitle
    }

    fun externalTitle(block: SurfComponentBuilder.() -> Unit) {
        externalTitle(SurfComponentBuilder(block))
    }

    fun canCloseWithEscape(canClose: Boolean) {
        this.canCloseWithEscape = canClose
    }

    fun preventClosingWithEscape(prevent: Boolean = true) {
        canCloseWithEscape = !prevent
    }

    /**
     * Whether a single-player world pauses while this dialog is open.
     */
    fun pause(pause: Boolean) {
        this.pause = pause
    }

    fun afterAction(afterAction: DialogAfterAction) {
        this.afterAction = afterAction
    }

    fun body(block: DialogBodyBuilder.() -> Unit) {
        bodies.addAll(dialogBody(block))
    }

    fun input(block: DialogInputBuilder.() -> Unit) {
        inputs.addAll(dialogInput(block))
    }

    internal fun build(): DialogMetadata {
        val title = title
        require(title != null) { "Dialog base title must not be null" }

        return DialogMetadata(
            title,
            externalTitle,
            canCloseWithEscape,
            pause,
            afterAction,
            bodies,
            inputs,
        )
    }
}

fun dialogBase(block: DialogBaseBuilder.() -> Unit): DialogMetadata {
    return DialogBaseBuilder().apply(block).build()
}
