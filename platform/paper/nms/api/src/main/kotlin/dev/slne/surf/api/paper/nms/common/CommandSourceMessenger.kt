package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import io.papermc.paper.command.brigadier.CommandSourceStack
import net.kyori.adventure.text.Component
import org.jetbrains.annotations.ApiStatus

/**
 * Sends to the source of a command line as Minecraft's own commands do, on every supported version.
 *
 * Callable from any thread.
 */
@InternalSurfApi
@ApiStatus.NonExtendable
interface CommandSourceMessenger {
    /**
     * Returns whether [source] shows nothing of what a command sends, as in a function.
     */
    fun isSilent(source: CommandSourceStack): Boolean

    /**
     * Sends [message] to the executor of [source] if it is a player, else to whoever issued the
     * line, and to nobody if [source] is silent. No gamerule hides it.
     */
    fun sendReply(source: CommandSourceStack, message: Component)

    /**
     * Shows [message] in red to whoever issued the line, unless [source] is silent or takes no
     * failures. No gamerule hides it.
     */
    fun sendFailure(source: CommandSourceStack, message: Component)
}
