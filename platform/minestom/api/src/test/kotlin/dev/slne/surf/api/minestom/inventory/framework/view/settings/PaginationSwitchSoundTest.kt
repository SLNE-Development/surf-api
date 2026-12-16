package dev.slne.surf.api.minestom.inventory.framework.view.settings

import dev.slne.surf.api.messages.adventure.key
import dev.slne.surf.api.minestom.inventory.framework.view.settings.builder.paginatedViewSettings
import net.kyori.adventure.sound.Sound
import kotlin.test.Test
import kotlin.test.assertEquals

class PaginationSwitchSoundTest {

    @Test
    fun `the default page-switch sound plays in the UI category`() {
        val sound = SurfViewSettingsDefaults.DEFAULT_PAGINATION_SWITCH_SOUND

        assertEquals(key("minecraft", "item.book.page_turn"), sound.name())
        assertEquals(Sound.Source.UI, sound.source())
    }

    @Test
    fun `a paginated view uses the default page-switch sound unless configured`() {
        val sound = paginatedViewSettings { }.paginationSwitchSound

        assertEquals(SurfViewSettingsDefaults.DEFAULT_PAGINATION_SWITCH_SOUND, sound)
    }
}
