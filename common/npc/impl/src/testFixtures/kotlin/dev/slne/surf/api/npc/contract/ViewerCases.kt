package dev.slne.surf.api.npc.contract

import net.kyori.adventure.text.Component

private val globalNpcSeenByAll = NpcContractCase(
    "every player sees a global NPC, also one who joins later",
) {
    val early = joinedPlayer()
    npcs.globalNpc(name = "keeper", location = origin)
    awaitNpc(early)

    val late = joinedPlayer(at(x = 3.0))

    awaitNpc(late)
}

private val viewerNpcSeenByViewers = NpcContractCase("only the viewers of a viewer NPC see it") {
    val first = joinedPlayer()
    val second = joinedPlayer(at(x = 3.0))
    val npc = npcs.viewerNpc(name = "guide", location = origin, viewers = setOf(first.uuid)) {
        nameTag = Component.text("Guide")
    }
    runTicks(SETTLE_TICKS)
    awaitNpc(first)
    expectNoNpc(second)

    npc.addViewer(second.uuid)
    awaitNpc(second)

    npc.removeViewer(first.uuid)
    awaitNoNpc(first)
    awaitNpc(second)
}

private val viewerRemembered = NpcContractCase(
    "a viewer stays one over a rejoin, also one who was added before joining",
) {
    val player = newPlayer()
    npcs.viewerNpc(name = "guide", location = origin, viewers = setOf(player.uuid))
    runTicks(SETTLE_TICKS)

    player.join(at(z = 3.0))
    awaitNpc(player)

    player.quit()
    runTicks(SETTLE_TICKS)
    player.join(at(z = 3.0))
    awaitNpc(player)
}

internal val viewerCases: List<NpcContractCase> = listOf(
    globalNpcSeenByAll,
    viewerNpcSeenByViewers,
    viewerRemembered,
)
