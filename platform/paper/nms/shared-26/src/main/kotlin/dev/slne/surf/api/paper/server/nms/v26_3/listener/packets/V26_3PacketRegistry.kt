package dev.slne.surf.api.paper.server.nms.v26_3.listener.packets

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.NmsComponent
import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.common.PacketWrapping
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.DisconnectPacket
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.NmsClientboundPacket
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.SystemChatPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.CommandSuggestionPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.NmsServerboundPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.RenameItemPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.SignUpdatePacket
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.clientbound.V26_3ClientboundDisconnectPacketImpl
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.clientbound.V26_3ClientboundSystemChatPacketImpl
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.serverbound.V26_3CommandSuggestionPacketImpl
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.serverbound.V26_3RenameItemPacketImpl
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.serverbound.V26_3ServerboundCustomPayloadPacketImpl
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.serverbound.V26_3SignUpdatePacketImpl
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientCommonPacketListener
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket
import net.minecraft.network.protocol.common.ServerCommonPacketListener
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket
import net.minecraft.network.protocol.game.ServerboundRenameItemPacket
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket
import kotlin.reflect.KClass
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.ServerboundCustomPayloadPacket as ApiServerboundCustomPayloadPacket

/**
 * Maps the raw packets of this version to their [NmsPacket] wrappers.
 *
 * The packet classes are registered once at construction and never change, so every method is safe
 * to call from any thread.
 */
@Suppress("ClassName")
@OptIn(NmsUseWithCaution::class)
@NmsComponent
class V26_3PacketRegistry : PacketWrapping {
    private val serverboundPackets = HashMap<Class<*>, Registration>()
    private val clientboundPackets = HashMap<Class<*>, Registration>()

    init {
        // @formatter:off
        registerServerbound<_, SignUpdatePacket>(ServerboundSignUpdatePacket::class) {
            V26_3SignUpdatePacketImpl(it)
        }
        registerServerbound<_, RenameItemPacket>(ServerboundRenameItemPacket::class) {
            V26_3RenameItemPacketImpl(it)
        }
        registerServerbound<_, CommandSuggestionPacket>(ServerboundCommandSuggestionPacket::class) {
            V26_3CommandSuggestionPacketImpl(it)
        }
        registerServerbound<_, ApiServerboundCustomPayloadPacket>(
            ServerboundCustomPayloadPacket::class,
            accepts = V26_3ServerboundCustomPayloadPacketImpl::accepts,
            factory = { V26_3ServerboundCustomPayloadPacketImpl(it) },
        )

        registerClientbound<_, DisconnectPacket, _>(ClientboundDisconnectPacket::class) {
            V26_3ClientboundDisconnectPacketImpl(it)
        }
        registerClientbound<_, SystemChatPacket, _>(ClientboundSystemChatPacket::class) {
            V26_3ClientboundSystemChatPacketImpl(it)
        }
        // @formatter:on
    }

    override fun wrapperType(
        direction: PacketDirection,
        packetClass: Class<*>,
    ): Class<out NmsPacket>? {
        return registrations(direction)[packetClass]?.wrapperType
    }

    override fun wrap(direction: PacketDirection, packet: Any): NmsPacket? {
        return registrations(direction)[packet.javaClass]?.factory?.invoke(packet)
    }

    override fun unwrap(wrapper: NmsPacket): Any {
        return V26_3NmsPacketImpl.getFromApi(wrapper).nmsPacket
    }

    override fun rawPacketDirection(packetClass: Class<*>): PacketDirection? {
        return rawPacketDirectionOf(packetClass)
    }

    private fun registrations(direction: PacketDirection): Map<Class<*>, Registration> {
        return when (direction) {
            PacketDirection.SERVERBOUND -> serverboundPackets
            PacketDirection.CLIENTBOUND -> clientboundPackets
        }
    }

    private inline fun <
        Nms : Packet<out ServerCommonPacketListener>,
        reified Api : NmsServerboundPacket,
    > registerServerbound(
        nms: KClass<Nms>,
        noinline accepts: ((Nms) -> Boolean)? = null,
        noinline factory: (Nms) -> Api,
    ) {
        serverboundPackets[nms.java] = Registration(Api::class.java) { packet ->
            @Suppress("UNCHECKED_CAST")
            packet as Nms

            if (accepts == null || accepts(packet)) factory(packet) else null
        }
    }

    private inline fun <
        Nms : Packet<Listener>,
        reified Api : NmsClientboundPacket,
        Listener : ClientCommonPacketListener,
    > registerClientbound(
        nms: KClass<Nms>,
        noinline factory: (Nms) -> Api,
    ) {
        clientboundPackets[nms.java] = Registration(Api::class.java) { packet ->
            @Suppress("UNCHECKED_CAST")
            factory(packet as Nms)
        }
    }

    private class Registration(
        val wrapperType: Class<out NmsPacket>,
        val factory: (Any) -> NmsPacket?,
    )
}
