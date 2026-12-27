package dev.slne.surf.api.npc.contract

import dev.slne.surf.api.npc.GlobalNpc
import dev.slne.surf.api.npc.NpcPose
import dev.slne.surf.api.npc.NpcRotationType

private const val OWN_YAW = 45f
private const val OWN_PITCH = 10f

/**
 * A distance at which an NPC no longer turns towards a player, and still is seen.
 */
private const val OUT_OF_RANGE = 30.0

private val fixedRotation = NpcContractCase(
    "a fixed NPC keeps the yaw and pitch of its location, and new ones turn the same body",
) {
    val player = joinedPlayer()
    val npc = npcs.globalNpc(
        name = "keeper",
        location = origin.copy(yaw = OWN_YAW, pitch = OWN_PITCH),
    )
    runTicks(SETTLE_TICKS)
    val before = awaitNpc(player, "its own rotation") { hasOwnRotation(it) }

    npc.teleport(origin.copy(yaw = -135f, pitch = -10f))

    val after = awaitNpc(player, "the new rotation") { isTurnedTo(it, yaw = -135f, pitch = -10f) }
    expectEquals(before.entityId, after.entityId, "the body")
}

private val turnsTowardsEachPlayer = NpcContractCase(
    "an NPC that turns per player faces each nearby player separately",
) {
    val south = joinedPlayer(at(z = 3.0))
    turningNpc()
    awaitNpc(south, "the NPC facing south") { isTurnedTo(it, yaw = 0f) }

    val east = joinedPlayer(at(x = 3.0))
    awaitNpc(east, "the NPC facing east") { isTurnedTo(it, yaw = -90f) }
    runTicks(SETTLE_TICKS)
    awaitNpc(south, "the NPC facing south") { isTurnedTo(it, yaw = 0f) }

    south.teleport(at(x = -3.0))
    awaitNpc(south, "the NPC facing west") { isTurnedTo(it, yaw = 90f) }
    awaitNpc(east, "the NPC facing east") { isTurnedTo(it, yaw = -90f) }

    south.teleport(at(z = OUT_OF_RANGE))
    awaitNpc(south, "its own rotation") { hasOwnRotation(it) }
}

private val newOwnYawWhileTurned = NpcContractCase(
    "a new yaw of its location does not turn an NPC away from a nearby player",
) {
    val player = joinedPlayer()
    val npc = turningNpc()
    awaitNpc(player, "the NPC facing the player") { isTurnedTo(it, yaw = 0f) }

    npc.teleport(origin.copy(yaw = 135f, pitch = -10f))
    runTicks(SETTLE_TICKS)

    awaitNpc(player, "the NPC facing the player") { isTurnedTo(it, yaw = 0f) }

    player.teleport(at(z = OUT_OF_RANGE))
    awaitNpc(player, "the new own rotation") { isTurnedTo(it, yaw = 135f, pitch = -10f) }
}

private val rotationTypeChanged = NpcContractCase(
    "an NPC that starts and stops turning per player does so on the same body",
) {
    val player = joinedPlayer()
    val location = origin.copy(yaw = OWN_YAW, pitch = OWN_PITCH)
    val npc = npcs.globalNpc(name = "keeper", location = location)
    val before = awaitNpc(player, "its own rotation") { hasOwnRotation(it) }

    npc.rotationType = NpcRotationType.PER_PLAYER

    val turned = awaitNpc(player, "the NPC facing the player") { isTurnedTo(it, yaw = 0f) }
    expectEquals(before.entityId, turned.entityId, "the body")

    npc.rotationType = NpcRotationType.FIXED

    val after = awaitNpc(player, "its own rotation") { hasOwnRotation(it) }
    expectEquals(before.entityId, after.entityId, "the body")
}

private val sleepingNpcStill = NpcContractCase("a sleeping NPC does not turn") {
    val player = joinedPlayer()
    val npc = turningNpc()
    awaitNpc(player, "the NPC facing the player") { isTurnedTo(it, yaw = 0f) }

    npc.pose = NpcPose.SLEEPING
    runTicks(SETTLE_TICKS)

    awaitNpc(player, "its own rotation") { hasOwnRotation(it) }
}

internal val rotationCases: List<NpcContractCase> = listOf(
    fixedRotation,
    turnsTowardsEachPlayer,
    newOwnYawWhileTurned,
    rotationTypeChanged,
    sleepingNpcStill,
)

private fun NpcContractHarness.turningNpc(): GlobalNpc {
    val location = origin.copy(yaw = OWN_YAW, pitch = OWN_PITCH)

    return npcs.globalNpc(name = "keeper", location = location) {
        rotationType = NpcRotationType.PER_PLAYER
    }
}

private fun hasOwnRotation(npc: SeenNpc): Boolean {
    return isTurnedTo(npc, yaw = OWN_YAW, pitch = OWN_PITCH)
}
