@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.dialog

import dev.slne.surf.api.paper.dialog.builder.*
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsCommonBridge
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry
import org.bukkit.entity.Player

/**
 * Builds a [Dialog] from Paper's registry entry builder.
 *
 * The receiver carries [SurfDialogDsl], so a block nested in [base] or [type] cannot call the
 * members of this builder.
 */
fun dialog(builder: @SurfDialogDsl DialogRegistryEntry.Builder.() -> Unit): Dialog {
    return Dialog.create { it.empty().apply(builder) }
}

fun DialogRegistryEntry.Builder.base(block: DialogBaseBuilder.() -> Unit) {
    base(dialogBase(block))
}

fun DialogRegistryEntry.Builder.type(block: DialogTypeBuilder.() -> Unit) {
    type(dialogType(block))
}

@NmsUseWithCaution
fun Player.clearDialogs(showEmptyDialogBefore: Boolean = false) {
    SurfPaperNmsCommonBridge.instance.clearDialogs(this, showEmptyDialogBefore)
}
