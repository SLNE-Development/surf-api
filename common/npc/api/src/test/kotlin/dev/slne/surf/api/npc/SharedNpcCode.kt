package dev.slne.surf.api.npc

import dev.slne.surf.api.event.SurfEventHandler
import dev.slne.surf.api.messages.adventure.sendText
import net.kyori.adventure.key.Key
import org.springframework.stereotype.Component
import java.util.*

val SHOP_ID = npcPropertyKey<String>(Key.key("shop", "id"))

val SHOPKEEPER_SKIN = NpcSkin(value = "shopkeeper")

val NIGHT_SKIN = NpcSkin(value = "night", signature = "signature")

fun NpcBuilder.shopkeeper(shopId: String, openShop: (UUID, String) -> Unit) {
    nameTag { primary("Shop") }
    skin = SHOPKEEPER_SKIN
    scale = 1.5
    rotationType = NpcRotationType.PER_PLAYER
    this[SHOP_ID] = shopId

    onInteract { event ->
        when (event.type) {
            NpcInteractionType.RIGHT_CLICK -> openShop(event.playerUuid, shopId)
            NpcInteractionType.LEFT_CLICK -> event.audience.sendText { info("Right-click to open") }
        }
    }
}

fun showNightShift(npc: Npc) {
    npc.update {
        skin = NIGHT_SKIN
        pose = NpcPose.SLEEPING
    }
}

interface ShopService {
    fun open(playerUuid: UUID, shopId: String)
}

@Component
class ShopListener(private val shops: ShopService) {

    @SurfEventHandler
    fun onInteract(event: NpcInteractEvent) {
        val shopId = event.npc[SHOP_ID] ?: return
        shops.open(event.playerUuid, shopId)
    }
}
