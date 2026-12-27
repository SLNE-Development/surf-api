package dev.slne.surf.api.npc.contract

import dev.slne.surf.api.npc.NpcLocation
import kotlin.math.min

/**
 * Within this many ticks a change shows, without waiting for the repair.
 */
internal const val NEXT_TICKS = 10

/**
 * Within this many ticks the repair, which runs every second, has healed a body.
 */
internal const val REPAIR_TICKS = 30

/**
 * After this many ticks nothing is pending, two repairs included.
 */
internal const val SETTLE_TICKS = 45

private const val ANGLE_TOLERANCE = 3f

/**
 * The location [x] and [z] blocks from the origin.
 */
internal fun NpcContractHarness.at(x: Double = 0.0, z: Double = 0.0): NpcLocation {
    return origin.copy(x = origin.x + x, z = origin.z + z)
}

internal fun NpcContractHarness.joinedPlayer(
    location: NpcLocation = at(z = 3.0),
): NpcContractPlayer {
    val player = newPlayer()
    player.join(location)

    return player
}

/**
 * Runs ticks until [condition] holds, at most [ticks] of them.
 */
internal fun NpcContractHarness.await(
    description: String,
    ticks: Int = NEXT_TICKS,
    condition: () -> Boolean,
) {
    repeat(ticks) {
        if (condition()) return

        runTicks(1)
    }

    expect(condition()) { "Waited $ticks ticks in vain for $description." }
}

/**
 * Runs ticks until [player] sees exactly one NPC and it fulfils [isExpected].
 */
internal fun NpcContractHarness.awaitNpc(
    player: NpcContractPlayer,
    description: String = "one NPC",
    ticks: Int = NEXT_TICKS,
    isExpected: (SeenNpc) -> Boolean = { true },
): SeenNpc {
    repeat(ticks) {
        val npc = player.seenNpcs.singleOrNull()
        if (npc != null && isExpected(npc)) return npc

        runTicks(1)
    }

    val seen = player.seenNpcs
    expect(seen.size == 1 && isExpected(seen.single())) {
        "Within $ticks ticks the player did not see $description, but $seen."
    }

    return seen.single()
}

internal fun NpcContractHarness.awaitNoNpc(player: NpcContractPlayer) {
    await("the NPC to disappear for the player") { player.seenNpcs.isEmpty() }
    expectNoNpc(player)
}

internal fun expectNoNpc(player: NpcContractPlayer) {
    expectEquals(emptyList(), player.seenNpcs, "the NPCs the player sees")
    expectEquals(0, player.strayNameTags, "the name tags without a mannequin")
}

internal fun expect(condition: Boolean, message: () -> String) {
    if (!condition) {
        throw AssertionError(message())
    }
}

internal fun <T> expectEquals(expected: T, actual: T, what: String) {
    expect(expected == actual) { "Expected $expected for $what, but got $actual." }
}

internal inline fun <reified T : Throwable> expectFailure(what: String, action: () -> Unit) {
    val failure = runCatching(action).exceptionOrNull()

    expect(failure is T) { "Expected a ${T::class.simpleName} from $what, but got $failure." }
}

/**
 * Whether the head of [npc] has [yaw] and [pitch], as far as the protocol can tell.
 */
internal fun isTurnedTo(npc: SeenNpc, yaw: Float, pitch: Float = 0f): Boolean {
    return isSameAngle(npc.location.yaw, yaw) && isSameAngle(npc.location.pitch, pitch)
}

private fun isSameAngle(first: Float, second: Float): Boolean {
    val difference = (first - second).mod(360f)

    return min(difference, 360f - difference) < ANGLE_TOLERANCE
}
