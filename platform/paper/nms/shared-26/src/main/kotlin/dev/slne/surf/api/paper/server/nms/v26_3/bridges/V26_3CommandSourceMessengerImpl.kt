package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import dev.slne.surf.api.paper.nms.common.CommandSourceMessenger
import dev.slne.surf.api.paper.nms.common.NmsComponent
import io.papermc.paper.adventure.PaperAdventure
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.PaperCommandSourceStack
import net.kyori.adventure.text.Component

/**
 * Uses the server's own source. Paper's `sendReply` and `sendFailure` are missing before 26.3, and
 * its `sendFailure` does not color the message.
 */
@Suppress("ClassName")
@NmsComponent
class V26_3CommandSourceMessengerImpl : CommandSourceMessenger {

    override fun isSilent(source: CommandSourceStack): Boolean {
        return source.handle().isSilent
    }

    override fun sendReply(source: CommandSourceStack, message: Component) {
        source.handle().sendSystemMessage(PaperAdventure.asVanilla(message))
    }

    override fun sendFailure(source: CommandSourceStack, message: Component) {
        source.handle().sendFailure(PaperAdventure.asVanilla(message))
    }

    private fun CommandSourceStack.handle() = (this as PaperCommandSourceStack).handle
}
