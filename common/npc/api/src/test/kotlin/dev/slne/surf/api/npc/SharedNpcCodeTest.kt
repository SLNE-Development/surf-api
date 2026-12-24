package dev.slne.surf.api.npc

import dev.slne.surf.api.messages.adventure.buildText
import io.mockk.*
import net.kyori.adventure.audience.Audience
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedNpcCodeTest {

    private val playerUuid = UUID.randomUUID()

    @Test
    fun `a shared builder function configures the npc and opens its shop on a right click`() {
        val builder = mockk<NpcBuilder>(relaxed = true)
        val handler = slot<(NpcInteractEvent) -> Unit>()
        every { builder.onInteract(capture(handler)) } just Runs
        val opened = ArrayList<Pair<UUID, String>>()

        builder.shopkeeper("main") { uuid, shopId -> opened += uuid to shopId }
        handler.captured(click(mockk(), NpcInteractionType.RIGHT_CLICK))

        verify { builder.nameTag = buildText { primary("Shop") } }
        verify { builder.rotationType = NpcRotationType.PER_PLAYER }
        verify { builder[SHOP_ID] = "main" }
        assertEquals(listOf(playerUuid to "main"), opened)
    }

    @Test
    fun `a listener reads the property of the clicked npc`() {
        val npc = mockk<Npc> { every { this@mockk[SHOP_ID] } returns "main" }
        val shops = mockk<ShopService>(relaxed = true)

        ShopListener(shops).onInteract(click(npc, NpcInteractionType.RIGHT_CLICK))

        verify { shops.open(playerUuid, "main") }
    }

    private fun click(npc: Npc, type: NpcInteractionType): NpcInteractEvent {
        return NpcInteractEvent(
            npc = npc,
            playerUuid = playerUuid,
            audience = Audience.empty(),
            type = type,
        )
    }
}
