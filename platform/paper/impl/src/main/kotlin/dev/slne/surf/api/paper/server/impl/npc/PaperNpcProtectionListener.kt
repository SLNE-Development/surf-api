package dev.slne.surf.api.paper.server.impl.npc

import dev.slne.surf.api.paper.event.BukkitListener
import org.bukkit.entity.Entity
import org.bukkit.event.Cancellable
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityPotionEffectEvent

/**
 * Keeps damage and potion effects off the bodies of NPCs.
 *
 * Invulnerability alone does not: creative players and sources that bypass it, such as the void and
 * `/kill`, would still damage a mannequin.
 *
 * The void and `/kill` remove a name tag, which is a text display, without a damage event to
 * cancel. The repair then replaces the whole body.
 */
@BukkitListener
internal class PaperNpcProtectionListener(private val platform: PaperNpcPlatform) : Listener {

    @EventHandler(priority = EventPriority.LOWEST)
    fun onDamage(event: EntityDamageEvent) {
        cancelForBody(event.entity, event)
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onPotionEffect(event: EntityPotionEffectEvent) {
        cancelForBody(event.entity, event)
    }

    private fun cancelForBody(entity: Entity, event: Cancellable) {
        if (platform.bodyEntities.containsKey(entity.uniqueId)) {
            event.isCancelled = true
        }
    }
}
