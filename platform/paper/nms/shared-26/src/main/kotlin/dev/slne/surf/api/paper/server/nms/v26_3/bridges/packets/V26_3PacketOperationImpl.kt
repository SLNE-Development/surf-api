package dev.slne.surf.api.paper.server.nms.v26_3.bridges.packets

import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.paper.server.nms.v26_3.extensions.toNms
import net.minecraft.network.protocol.BundlerInfo
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import org.bukkit.entity.Player
import java.util.*

@Suppress("ClassName")
class V26_3PacketOperationImpl private constructor(
    private var hasNoSteps: Boolean = false,
    private var operation: Operation,
) : PacketOperation {

    override fun execute(player: Player) {
        val connection = player.toNms().connection
        val packets = collectPackets(player)

        if (packets.isEmpty()) {
            return
        }

        if (packets.size == 1) {
            connection.send(packets.first())

            return
        }

        for (bundle in packets.chunked(BundlerInfo.BUNDLE_SIZE_LIMIT)) {
            if (bundle.size == 1) {
                connection.send(bundle.first())
            } else {
                connection.send(ClientboundBundlePacket(bundle))
            }
        }
    }

    internal fun collectPackets(player: Player): LinkedList<Packet<in ClientGamePacketListener>> {
        return operation.apply(player, LinkedList())
    }

    override fun add(operation: PacketOperation): V26_3PacketOperationImpl {
        require(operation is V26_3PacketOperationImpl) {
            "operation must be an instance of V26_3PacketOperationImpl"
        }

        this.operation = this.operation.andThen(operation.operation)
        hasNoSteps = hasNoSteps && operation.hasNoSteps

        return this
    }

    override fun plus(other: PacketOperation): V26_3PacketOperationImpl {
        return V26_3PacketOperationImpl(hasNoSteps, operation).add(other)
    }

    override fun isEmpty(): Boolean = hasNoSteps

    fun interface Operation {
        fun apply(
            player: Player,
            packets: LinkedList<Packet<in ClientGamePacketListener>>,
        ): LinkedList<Packet<in ClientGamePacketListener>>

        fun andThen(after: Operation): Operation {
            return Operation { player, packets ->
                after.apply(player, apply(player, packets))
            }
        }
    }

    companion object {
        fun empty(): V26_3PacketOperationImpl {
            return V26_3PacketOperationImpl(hasNoSteps = true) { _, packets -> packets }
        }

        fun complex(operation: Operation): V26_3PacketOperationImpl {
            return V26_3PacketOperationImpl(operation = operation)
        }

        fun multi(
            operation: (
                player: Player,
                packets: LinkedList<Packet<in ClientGamePacketListener>>,
            ) -> Unit,
        ): V26_3PacketOperationImpl {
            return V26_3PacketOperationImpl { player, packets ->
                operation(player, packets)
                packets
            }
        }

        fun simple(
            packetSupplier: (Player) -> Packet<in ClientGamePacketListener>,
        ): V26_3PacketOperationImpl {
            return V26_3PacketOperationImpl { player, packets ->
                packets.add(packetSupplier(player))
                packets
            }
        }

        fun task(task: (Player) -> Unit): V26_3PacketOperationImpl {
            return V26_3PacketOperationImpl { player, packets ->
                task(player)
                packets
            }
        }
    }
}
