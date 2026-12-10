@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.dialog

import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import dev.slne.surf.api.paper.dialog.builder.SurfDialogDsl
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry
import net.kyori.adventure.text.Component
import org.jetbrains.annotations.Range

fun noticeDialog(builder: @SurfDialogDsl DialogRegistryEntry.Builder.() -> Unit): Dialog {
    return dialog {
        builder()
        type { notice() }
    }
}

fun noticeDialog(
    title: Component,
    notice: Component,
    width: @Range(from = 1, to = 1024) Int? = null,
): Dialog {
    return noticeDialog {
        base {
            title(title)
            body {
                plainMessage(notice, width)
            }
        }
    }
}

fun noticeDialogWithBuilder(
    title: Component,
    width: @Range(from = 1, to = 1024) Int? = null,
    notice: SurfComponentBuilder.() -> Unit,
): Dialog = noticeDialog(title, SurfComponentBuilder(notice), width)