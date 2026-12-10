package dev.slne.surf.api.paper.server.nms.v26_4.packet.listener

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.CommandSendPacketBlockerListener
import dev.slne.surf.api.paper.packet.listener.listener.annotation.ClientboundListener
import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.protocol.game.ClientboundCommandsPacket
import net.minecraft.server.level.ServerPlayer
import java.util.*


@Suppress("ClassName")
@OptIn(NmsUseWithCaution::class)
class V26_4CommandSendPacketBlockerListenerImpl(blockedPlayers: Set<UUID>) :
    CommandSendPacketBlockerListener(blockedPlayers) {

    private val loadingCommandsDispatcher = CommandDispatcher<CommandSourceStack>()
    private val commandNodeInspector = object : ClientboundCommandsPacket.NodeInspector<CommandSourceStack> {
        override fun isExecutable(node: CommandNode<out CommandSourceStack>): Boolean {
            return false
        }

        override fun isRestricted(node: CommandNode<out CommandSourceStack>): Boolean {
            return false
        }
    }

    init {
        loadingCommandsDispatcher.register(LiteralArgumentBuilder.literal("commands-are-loading"))
    }

    @ClientboundListener
    fun onClientboundCommandsPacket(
        packet: ClientboundCommandsPacket,
        player: ServerPlayer
    ): ClientboundCommandsPacket? {
        if (blockedPlayers.contains(player.uuid)) {
            return if (receivedFirstCommandPacket.add(player.uuid)) {
                ClientboundCommandsPacket(loadingCommandsDispatcher.root, commandNodeInspector)
            } else {
                null
            }
        }

        return packet
    }
}
