package dev.slne.surf.api.npc.contract

import dev.slne.surf.api.event.on
import dev.slne.surf.api.npc.NpcInteractEvent
import dev.slne.surf.api.npc.NpcInteractionType
import dev.slne.surf.api.npc.impl.NpcHand
import dev.slne.surf.api.npc.npcPropertyKey
import net.kyori.adventure.key.Key
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Longer than the window in which a click suppresses the interaction that follows it.
 */
private const val CLICK_TICKS = 5

private val SHOP_ID = npcPropertyKey<String>(Key.key("surf", "shop"))

private val offHandWithoutEvent = NpcContractCase(
    "a right click with an item in each hand gives one event",
) {
    val player = joinedPlayer()
    player.hold(NpcHand.MAIN_HAND, Key.key("apple"))
    player.hold(NpcHand.OFF_HAND, Key.key("snowball"))
    npcs.globalNpc(name = "keeper", location = origin)
    val seen = awaitNpc(player)

    val events = eventsDuring {
        player.click(seen, NpcInteractionType.RIGHT_CLICK)
        runTicks(SETTLE_TICKS)
    }

    expectEquals(1, events.size, "the number of events")
}

private val heldItemsUnused = NpcContractCase("a click uses no held item, and the next use works") {
    val player = joinedPlayer()
    player.hold(NpcHand.MAIN_HAND, Key.key("apple"))
    player.hold(NpcHand.OFF_HAND, Key.key("snowball"))
    npcs.globalNpc(name = "keeper", location = origin)
    val seen = awaitNpc(player)

    for (type in NpcInteractionType.entries) {
        player.click(seen, type)
        runTicks(CLICK_TICKS)
    }
    expectEquals(0, player.itemUses, "the item uses of the clicks")

    player.useItem(NpcHand.MAIN_HAND)
    player.useItem(NpcHand.OFF_HAND)

    await("the use of both items") { player.itemUses == 2 }
}

private val removedViewerIgnored = NpcContractCase(
    "a click of a viewer who was just removed is ignored",
) {
    val player = joinedPlayer()
    val npc = npcs.viewerNpc(name = "guide", location = origin, viewers = setOf(player.uuid))
    val seen = awaitNpc(player)

    val events = eventsDuring {
        npc.removeViewer(player.uuid)
        player.click(seen, NpcInteractionType.RIGHT_CLICK)
        runTicks(SETTLE_TICKS)
    }

    expectEquals(emptyList(), events, "the events")
}

private val deletedNpcIgnored = NpcContractCase(
    "a click on an NPC that was just deleted is ignored",
) {
    val player = joinedPlayer()
    val journal = CopyOnWriteArrayList<String>()
    val npc = npcs.globalNpc(name = "keeper", location = origin) {
        onInteract { journal.add("handler") }
    }
    val seen = awaitNpc(player)

    val events = eventsDuring {
        npc.delete()
        player.click(seen, NpcInteractionType.LEFT_CLICK)
        runTicks(SETTLE_TICKS)
    }

    expectEquals(emptyList(), journal, "the handler calls")
    expectEquals(emptyList(), events, "the events")
}

private val throwingHandler = NpcContractCase(
    "a click handler that throws stops neither the next handler nor the bus",
) {
    val player = joinedPlayer()
    val journal = CopyOnWriteArrayList<String>()
    npcs.globalNpc(name = "keeper", location = origin) {
        onInteract { error("The handler fails.") }
        onInteract { journal.add("second") }
    }
    val seen = awaitNpc(player)

    val events = eventsDuring {
        player.click(seen, NpcInteractionType.RIGHT_CLICK)
        await("the second handler") { journal.isNotEmpty() }
        runTicks(CLICK_TICKS)
    }

    expectEquals(listOf("second"), journal, "the handler calls")
    expectEquals(1, events.size, "the number of events")
}

internal val clickCases: List<NpcContractCase> = NpcInteractionType.entries.map(::clickCase) +
    listOf(
        offHandWithoutEvent,
        heldItemsUnused,
        removedViewerIgnored,
        deletedNpcIgnored,
        throwingHandler,
    )

private fun clickCase(type: NpcInteractionType): NpcContractCase {
    val click = type.name.lowercase().replace('_', ' ')
    val name = "a $click gives one event, first to the handlers of the NPC and then to the bus"

    return NpcContractCase(name) {
        val player = joinedPlayer()
        val journal = CopyOnWriteArrayList<String>()
        val npc = npcs.globalNpc(name = "keeper", location = origin) {
            this[SHOP_ID] = "main"
            onInteract { journal.add("handler") }
        }
        val seen = awaitNpc(player)

        val events = eventsDuring(onEvent = { journal.add("bus") }) {
            player.click(seen, type)
            await("the event of the click") { "bus" in journal }
            runTicks(CLICK_TICKS)
        }

        expectEquals(listOf("handler", "bus"), journal, "the order of the click")
        val event = events.single()
        expectEquals(npc, event.npc, "the clicked NPC")
        expectEquals(player.uuid, event.playerUuid, "the clicking player")
        expectEquals(type, event.type, "the mouse button")
        expectEquals("main", event.npc[SHOP_ID], "the property of the clicked NPC")
    }
}

/**
 * Runs [block] and returns the click events that reached the bus meanwhile.
 *
 * @param onEvent runs in the listener, for every event
 */
private fun NpcContractHarness.eventsDuring(
    onEvent: () -> Unit = {},
    block: () -> Unit,
): List<NpcInteractEvent> {
    val events = CopyOnWriteArrayList<NpcInteractEvent>()
    val subscription = eventBus.on<NpcInteractEvent> { event ->
        events.add(event)
        onEvent()
    }

    subscription.use { block() }

    return events
}
