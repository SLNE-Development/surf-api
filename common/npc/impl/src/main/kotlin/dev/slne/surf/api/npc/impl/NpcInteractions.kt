package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.event.SurfEventBus
import dev.slne.surf.api.npc.NpcInteractEvent
import dev.slne.surf.api.npc.ViewerNpc
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience
import org.springframework.stereotype.Component

/**
 * Turns the clicks on NPCs that the platform reports into [NpcInteractEvent]s.
 *
 * A server has one instance. Thread-safe.
 */
@InternalSurfApi
@Component
class NpcInteractions(
    private val eventBus: SurfEventBus,
    private val clickGuard: NpcClickGuard,
) {

    /**
     * Handles [click] on [npc], on the thread that owns the player.
     *
     * A click of a player who is not a viewer of a [ViewerNpc] is ignored. Every other click is
     * remembered by the [NpcClickGuard]. A click with the main hand on an NPC that is not deleted
     * fires one event: the handlers of the builder get it first, then the listeners on the event
     * bus. A handler that fails is logged and does not stop the others, and a delete during the
     * event does not cut it short.
     *
     * @param audience the player, for the event
     * @param tick the server tick of the click
     */
    fun click(npc: ManagedNpc, click: NpcClick, audience: Audience, tick: Long) {
        if (npc is ViewerNpc && click.playerUuid !in npc.viewers) return

        clickGuard.remember(click, tick)

        if (click.hand == NpcHand.OFF_HAND || npc.isDeleted) return

        val event = NpcInteractEvent(npc, click.playerUuid, audience, click.type)

        for (handler in npc.interactHandlers) {
            try {
                handler(event)
            } catch (e: Throwable) {
                log.atSevere()
                    .withCause(e)
                    .log(
                        "A click handler of the NPC %s of the plugin %s failed",
                        npc.name,
                        npc.owner,
                    )
            }
        }

        eventBus.callSync(event)
    }

    private companion object {
        val log = logger()
    }
}
