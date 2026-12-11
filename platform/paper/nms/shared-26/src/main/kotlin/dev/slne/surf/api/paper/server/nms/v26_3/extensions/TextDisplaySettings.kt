package dev.slne.surf.api.paper.server.nms.v26_3.extensions

import dev.slne.surf.api.paper.nms.bridges.packets.entity.TextDisplaySettings
import net.kyori.adventure.text.format.ShadowColor

/**
 * The background color in the `0xAARRGGBB` layout of the text display's background entity data.
 */
internal fun TextDisplaySettings.backgroundArgb(): Int {
    val color = backgroundColor

    if (color is ShadowColor) {
        return color.value()
    }

    return ((color.alpha() and 0xff) shl 24) or
        ((color.red() and 0xff) shl 16) or
        ((color.green() and 0xff) shl 8) or
        (color.blue() and 0xff)
}
