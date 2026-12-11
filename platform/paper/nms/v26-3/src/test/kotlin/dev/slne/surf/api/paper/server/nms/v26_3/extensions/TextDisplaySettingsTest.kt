package dev.slne.surf.api.paper.server.nms.v26_3.extensions

import dev.slne.surf.api.paper.nms.bridges.packets.entity.TextDisplaySettings
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.util.ARGBLike
import kotlin.test.Test
import kotlin.test.assertEquals

class TextDisplaySettingsTest {

    @Test
    fun `the default background is black at a quarter opacity`() {
        val settings = TextDisplaySettings.create { }

        assertEquals(0x40000000, settings.backgroundArgb())
    }

    @Test
    fun `a translucent shadow color keeps its alpha`() {
        val settings = TextDisplaySettings.create {
            backgroundColor = ShadowColor.shadowColor(0x80123456.toInt())
        }

        assertEquals(0x80123456.toInt(), settings.backgroundArgb())
    }

    @Test
    fun `any ARGBLike keeps its alpha`() {
        val color = object : ARGBLike {
            override fun alpha(): Int = 0x7F
            override fun red(): Int = 0x12
            override fun green(): Int = 0x34
            override fun blue(): Int = 0x56
        }
        val settings = TextDisplaySettings.create { backgroundColor = color }

        assertEquals(0x7F123456, settings.backgroundArgb())
    }
}
