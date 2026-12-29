package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.server.harness.PaperServer
import org.geysermc.mcprotocollib.network.packet.Packet
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.*
import org.junit.jupiter.api.Assertions.fail
import kotlin.math.abs

private const val ANGLE_TOLERANCE = 3f
private const val SAME_PLACE = 0.01

/**
 * What the probe's `dslprobe staff` command logs on every start, on purpose.
 */
private const val PROBE_START_ERROR = "NullCommandSender cannot be cast"

/**
 * What the server logs when it sends a message to a bot whose connection has just closed, such as
 * the quit message of another bot that leaves at the same moment.
 */
private const val CLOSED_CONNECTION = "StacklessClosedChannelException"

/**
 * The lines of the current run that report an error, without the one of the probe's start, those
 * of a closed connection and those that contain one of [expected].
 */
internal fun PaperServer.errorLines(expected: List<String> = emptyList()): List<String> {
    val ignored = expected + PROBE_START_ERROR + CLOSED_CONNECTION

    return lines().filter { line ->
        val isError = "ERROR]" in line && "No key layers" !in line ||
            "SEVERE" in line ||
            "Thread failed" in line ||
            "ThreadViolation" in line ||
            "Exception" in line ||
            "refused to spawn" in line

        isError && ignored.none { it in line }
    }
}

/**
 * Waits for the first NPC clicks since the last request, which this request takes.
 */
internal fun Probe.awaitClicks(): String {
    var clicks = "none"
    pollUntil {
        clicks = request("npc", "clicks")
        clicks != "none"
    }

    return clicks
}

/**
 * Waits until the client of the bot shows one mannequin at [x] and [z] that matches [predicate],
 * and returns it.
 */
internal fun Bot.awaitMannequin(
    x: Double,
    z: Double,
    description: String = "an NPC",
    predicate: (SeenMannequin) -> Boolean = { true },
): SeenMannequin {
    var match: SeenMannequin? = null

    val isSeen = pollUntil {
        match = mannequinsAt(x, z).singleOrNull()?.takeIf(predicate)
        match != null
    }
    if (!isSeen) {
        fail<Unit>("$name never saw $description at $x $z, but ${mannequinsAt(x, z)}.")
    }

    return checkNotNull(match)
}

internal fun Bot.mannequinsAt(x: Double, z: Double): List<SeenMannequin> {
    return clientWorld.npcs().mannequins.filter { mannequin ->
        abs(mannequin.position.x - x) < SAME_PLACE && abs(mannequin.position.z - z) < SAME_PLACE
    }
}

/**
 * Waits until the client of the bot shows the NPC at [x] and [z] with its head at [yaw] and
 * [pitch].
 */
internal fun Bot.awaitAngle(x: Double, z: Double, yaw: Float, pitch: Float = 0f): SeenMannequin {
    return awaitMannequin(x, z, "an NPC turned to $yaw/$pitch") { npc ->
        isSameAngle(npc.headYaw, yaw) && isSameAngle(npc.pitch, pitch)
    }
}

internal fun isSameAngle(first: Float, second: Float): Boolean {
    val difference = (first - second).mod(360f)

    return minOf(difference, 360f - difference) < ANGLE_TOLERANCE
}

/**
 * Whether the packet is about one of the entities [entityIds].
 */
internal fun Packet.concerns(entityIds: Set<Int>): Boolean {
    val named = when (this) {
        is ClientboundAddEntityPacket -> listOf(entityId)
        is ClientboundRemoveEntitiesPacket -> this.entityIds.toList()
        is ClientboundSetEntityDataPacket -> listOf(entityId)
        is ClientboundSetEquipmentPacket -> listOf(entityId)
        is ClientboundSetPassengersPacket -> passengerIds.toList() + entityId
        is ClientboundUpdateAttributesPacket -> listOf(entityId)
        is ClientboundRotateHeadPacket -> listOf(entityId)
        is ClientboundMoveEntityPosPacket -> listOf(entityId)
        is ClientboundMoveEntityRotPacket -> listOf(entityId)
        is ClientboundMoveEntityPosRotPacket -> listOf(entityId)
        is ClientboundSetEntityMotionPacket -> listOf(entityId)
        is ClientboundEntityPositionSyncPacket -> listOf(id)
        is ClientboundTeleportEntityPacket -> listOf(id)
        is ClientboundSwingAnimationPacket -> listOf(entityId)
        is ClientboundHurtAnimationPacket -> listOf(id)
        else -> emptyList()
    }

    return named.any { it in entityIds }
}
