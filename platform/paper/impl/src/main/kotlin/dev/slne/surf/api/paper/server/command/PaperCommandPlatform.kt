package dev.slne.surf.api.paper.server.command

import com.mojang.brigadier.Message
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.impl.CommandPlatform
import dev.slne.surf.api.messages.adventure.uuidOrNull
import dev.slne.surf.api.paper.coroutine.PaperDispatchersElement
import dev.slne.surf.api.paper.nms.common.CommandSourceMessenger
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.MessageComponentSerializer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Server
import org.bukkit.command.CommandSender
import org.bukkit.command.ConsoleCommandSender
import org.bukkit.command.RemoteConsoleCommandSender
import org.bukkit.entity.Player

/**
 * What the shared command implementation asks of Paper, Folia and SurfCanvas.
 *
 * A source belongs to the thread of its executor. Without one it belongs to the global region if it
 * is a console whose location no `/execute` changed, and to the region at its location otherwise.
 * On Paper the server thread is all of them.
 *
 * It calls only what every supported version has on [CommandSourceStack]; answers and failures go
 * through the [messenger] of the running version, except a failure for the console, see [report].
 */
internal class PaperCommandPlatform(
    private val server: Server,
    private val messenger: CommandSourceMessenger,
) : CommandPlatform<CommandSourceStack, CommandSender> {

    override fun senderOf(source: CommandSourceStack): CommandSender = source.sender

    override fun hasPermission(sender: CommandSender, permission: String): Boolean {
        return sender.hasPermission(permission)
    }

    override fun requestKey(source: CommandSourceStack): Any {
        val sender = source.sender

        return (sender as? Player)?.uniqueId ?: sender.uuidOrNull() ?: sender
    }

    override fun isOwned(source: CommandSourceStack): Boolean {
        val executor = source.executor
        if (executor != null) return server.isOwnedByCurrentRegion(executor)
        if (isUnmovedConsole(source)) return server.isGlobalTickThread

        return server.isOwnedByCurrentRegion(source.location)
    }

    override fun dispatcherOf(
        source: CommandSourceStack,
        scope: CoroutineScope,
    ): CoroutineDispatcher {
        val element = checkNotNull(scope.coroutineContext[PaperDispatchersElement]) {
            "The scope of a command does not belong to a plugin that runs on surf-api."
        }
        val dispatchers = element.dispatchers
        val executor = source.executor
        if (executor != null) return dispatchers.entity(executor)
        if (isUnmovedConsole(source)) return dispatchers.main

        return dispatchers.region(source.location)
    }

    override fun toMessage(component: Component): Message {
        return MessageComponentSerializer.message().serialize(component)
    }

    /**
     * Shows [failure] in red to whoever issued the line, and to nobody if [source] is silent.
     *
     * The console takes every failure and gets it as a plain message: the server logs what its own
     * failure path sends there with a `System chat:` prefix.
     */
    override fun report(source: CommandSourceStack, failure: CommandSyntaxException) {
        val message = MessageComponentSerializer.message().deserialize(failure.rawMessage)
        val sender = source.sender

        if (sender !is ConsoleCommandSender) {
            messenger.sendFailure(source, message)
        } else if (!messenger.isSilent(source)) {
            sender.sendMessage(message.colorIfAbsent(NamedTextColor.RED))
        }
    }

    /**
     * Sends [message] to the executor of [source] if it is a player, else to its sender, and
     * [toSender] to the sender if another player got the reply. A silent source sends nothing.
     *
     * The console gets a plain message, as in [report].
     */
    override fun reply(
        source: CommandSourceStack,
        message: Component,
        toSender: (() -> Component)?,
    ) {
        if (messenger.isSilent(source)) return

        val sender = source.sender
        val player = source.executor as? Player
        if (player == null && sender is ConsoleCommandSender) {
            sender.sendMessage(message)
        } else {
            messenger.sendReply(source, message)
        }

        if (toSender == null || player == null || player == sender) return

        sender.sendMessage(toSender())
    }

    /**
     * Returns whether [source] is a console where the server puts its source: at the respawn point
     * of the server, without a rotation, in the respawn world or, for a remote console, in the
     * overworld. With a respawn point outside the world border, the server puts its source
     * elsewhere, which counts as moved.
     */
    private fun isUnmovedConsole(source: CommandSourceStack): Boolean {
        val world = when (source.sender) {
            is ConsoleCommandSender -> server.respawnWorld
            is RemoteConsoleCommandSender -> server.worlds.first()
            else -> return false
        }
        val location = source.location
        val home = server.respawnWorld.spawnLocation

        return location.world == world &&
                location.x == home.x && location.y == home.y && location.z == home.z &&
                location.yaw == 0f && location.pitch == 0f
    }
}
