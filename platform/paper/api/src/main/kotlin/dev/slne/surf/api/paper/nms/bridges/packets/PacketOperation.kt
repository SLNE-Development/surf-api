package dev.slne.surf.api.paper.nms.bridges.packets

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import org.bukkit.entity.Player
import org.jetbrains.annotations.ApiStatus
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

/**
 * A sequence of clientbound packets that [execute] sends to one player, as one bundle when it
 * holds more than one packet.
 *
 * An operation is mutable: [add] and [plusAssign] append to the receiver. [plus] leaves both
 * operands unchanged and returns a new operation, so a statement `operation + other` whose result
 * is discarded has no effect: `operation` does not carry `other`.
 */
@ApiStatus.NonExtendable
interface PacketOperation {
    fun execute(player: Player)

    /**
     * Appends [operation] to this operation.
     *
     * @return this operation
     */
    fun add(operation: PacketOperation): PacketOperation
    fun isEmpty(): Boolean

    /**
     * Returns a new operation that runs this operation and then [other]. Neither operand changes.
     */
    operator fun plus(other: PacketOperation): PacketOperation

    /**
     * Appends [other] to this operation, so `operation += other` extends `operation` in place.
     *
     * Kotlin resolves `+=` to this function only for a `val`: on a `var` the compiler reports an
     * ambiguity with [plus], and `operation = operation + other` replaces the variable instead.
     */
    operator fun plusAssign(other: PacketOperation) {
        add(other)
    }

    companion object {
        @OptIn(NmsUseWithCaution::class)
        fun start(): PacketOperation {
            return SurfPaperNmsPacketBridges.instance.createEmptyPacketOperation()
        }
    }
}

/**
 * Builds a packet operation by configuring an empty one.
 *
 * Here `spawnPackets` is an injected `SurfPaperNmsSpawnPackets` bean:
 *
 * ```kotlin
 * PacketOperation { add(spawnPackets.despawn(ids)) }.execute(player)
 * ```
 */
@OptIn(ExperimentalContracts::class)
inline fun PacketOperation(block: PacketOperation.() -> Unit): PacketOperation {
    contract {
        callsInPlace(block, InvocationKind.EXACTLY_ONCE)
    }

    return PacketOperation.start().apply(block)
}
