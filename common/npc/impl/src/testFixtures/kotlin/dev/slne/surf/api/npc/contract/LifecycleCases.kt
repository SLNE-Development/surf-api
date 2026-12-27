package dev.slne.surf.api.npc.contract

import dev.slne.surf.api.npc.Npc
import net.kyori.adventure.text.Component

private const val FAR_AWAY = 4096.0

private val NAME_TAG = Component.text("Guide")

private val appearsInLoadedChunk = NpcContractCase(
    "a created or teleported NPC appears within the next ticks where its chunk is loaded",
) {
    val player = joinedPlayer()
    val npc = npcs.globalNpc(name = "keeper", location = origin)
    awaitNpc(player, "the created NPC") { it.location.isSamePosition(origin) }

    npc.teleport(at(x = 5.0))

    awaitNpc(player, "the teleported NPC") { it.location.isSamePosition(at(x = 5.0)) }
}

private val appearsWhenChunkLoads = NpcContractCase(
    "an NPC created in a chunk that is not loaded appears when it loads, and never loads it",
) {
    val far = at(x = FAR_AWAY)
    npcs.globalNpc(name = "keeper", location = far)
    runTicks(SETTLE_TICKS)
    expect(!isLoaded(far)) { "The NPC loaded its chunk." }

    load(far)
    val player = joinedPlayer(at(x = FAR_AWAY, z = 3.0))

    awaitNpc(player, "the NPC of the loaded chunk") { it.location.isSamePosition(far) }
}

private val teleportToUnloadedChunk = NpcContractCase(
    "an NPC teleported to a chunk that is not loaded is gone until that chunk loads",
) {
    val far = at(x = FAR_AWAY)
    val player = joinedPlayer()
    val npc = npcs.globalNpc(name = "keeper", location = origin) { nameTag = NAME_TAG }
    awaitNpc(player)

    npc.teleport(far)
    awaitNoNpc(player)
    runTicks(SETTLE_TICKS)
    expect(!isLoaded(far)) { "The NPC loaded its chunk." }

    load(far)
    player.teleport(at(x = FAR_AWAY, z = 3.0))

    awaitNpc(player, "the NPC of the loaded chunk") { it.location.isSamePosition(far) }
}

private val returnsAfterUnload = NpcContractCase(
    "an NPC of an unloaded chunk is gone and returns on load with its viewers and state",
) {
    val viewer = joinedPlayer()
    val other = joinedPlayer(at(x = 3.0))
    npcs.viewerNpc(name = "guide", location = origin, viewers = setOf(viewer.uuid)) {
        nameTag = NAME_TAG
        scale = 2.0
    }
    awaitNpc(viewer)

    unload(origin)
    runTicks(SETTLE_TICKS)
    expect(!isLoaded(origin)) { "The chunk is still loaded." }
    expectNoNpc(viewer)

    load(origin)

    awaitNpc(viewer, "the NPC with its state") { it.nameTag == NAME_TAG && it.scale == 2.0 }
    expectNoNpc(other)
}

private val returnsAfterForeignRemoval = NpcContractCase(
    "an NPC that others removed returns within a second",
) {
    val player = joinedPlayer()
    npcs.globalNpc(name = "keeper", location = origin) { nameTag = NAME_TAG }
    val removed = awaitNpc(player)

    removeByOthers(removed)

    awaitNpc(player, "a new body", ticks = REPAIR_TICKS) { it.entityId != removed.entityId }
    expectEquals(0, player.strayNameTags, "the name tags without a mannequin")
}

private val hiddenUntilVisible = NpcContractCase("a hidden NPC is gone until it is visible again") {
    val player = joinedPlayer()
    val npc = npcs.globalNpc(name = "keeper", location = origin) { nameTag = NAME_TAG }
    awaitNpc(player)

    npc.isVisible = false
    awaitNoNpc(player)
    reload(origin, ticksUnloaded = NEXT_TICKS)
    runTicks(SETTLE_TICKS)
    expectNoNpc(player)

    npc.isVisible = true

    awaitNpc(player, "the visible NPC") { it.nameTag == NAME_TAG }
}

private val goneAfterDelete = NpcContractCase("a deleted NPC is gone for good") {
    val player = joinedPlayer()
    val npc = npcs.globalNpc(name = "keeper", location = origin) { nameTag = NAME_TAG }
    awaitNpc(player)

    expect(npc.delete()) { "The NPC was already deleted." }
    expectEquals(null, npcs["keeper"], "the NPC of the name")
    awaitNoNpc(player)

    npc.teleport(at(x = 2.0))
    npc.isVisible = true
    reload(origin, ticksUnloaded = NEXT_TICKS)
    runTicks(SETTLE_TICKS)

    expectNoNpc(player)
}

internal val lifecycleCases: List<NpcContractCase> = listOf(
    appearsInLoadedChunk,
    appearsWhenChunkLoads,
    teleportToUnloadedChunk,
    returnsAfterUnload,
    viewerReloadCase(moment = "in the same tick", ticksUnloaded = 0),
    viewerReloadCase(moment = "a few ticks later", ticksUnloaded = 3),
    globalReloadCase(moment = "in the same tick", ticksUnloaded = 0),
    globalReloadCase(moment = "a few ticks later", ticksUnloaded = 3),
    returnsAfterForeignRemoval,
    hiddenUntilVisible,
    goneAfterDelete,
)

private fun viewerReloadCase(moment: String, ticksUnloaded: Int): NpcContractCase {
    val name = "a chunk that loads again $moment ends with one body for the same viewers"

    return NpcContractCase(name) {
        val viewer = joinedPlayer()
        val other = joinedPlayer(at(x = 3.0))
        val npc = npcs.viewerNpc(name = "guide", location = origin, viewers = setOf(viewer.uuid)) {
            nameTag = NAME_TAG
        }
        awaitNpc(viewer)

        expectOneBodyAfterReload(npc, viewer, ticksUnloaded = ticksUnloaded)
        expectNoNpc(other)
    }
}

/**
 * A body that a reload leaves behind has lost its viewers, so only a global NPC shows it to a
 * player.
 */
private fun globalReloadCase(moment: String, ticksUnloaded: Int): NpcContractCase {
    val name = "a chunk that loads again $moment ends with one body of a global NPC"

    return NpcContractCase(name) {
        val player = joinedPlayer()
        val npc = npcs.globalNpc(name = "keeper", location = origin) { nameTag = NAME_TAG }
        awaitNpc(player)

        expectOneBodyAfterReload(npc, player, ticksUnloaded = ticksUnloaded)
    }
}

/**
 * Reloads the chunk of [npc] while a change of its scale is pending.
 */
private fun NpcContractHarness.expectOneBodyAfterReload(
    npc: Npc,
    player: NpcContractPlayer,
    ticksUnloaded: Int,
) {
    npc.scale = 2.0
    reload(origin, ticksUnloaded = ticksUnloaded)
    runTicks(SETTLE_TICKS)

    awaitNpc(player, "one body with the new scale") { it.scale == 2.0 }
    expectEquals(0, player.strayNameTags, "the name tags without a mannequin")
}
