package dev.slne.surf.api.velocity.server.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.Message
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.velocitypowered.api.command.CommandSource
import com.velocitypowered.api.command.VelocityBrigadierMessage
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.proxy.command.brigadier.VelocityBrigadierCommandWrapper
import dev.slne.surf.api.command.impl.CommandPlatform
import dev.slne.surf.api.command.impl.CommandTranslations
import dev.slne.surf.api.messages.adventure.uuidOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.format.NamedTextColor

/**
 * What the shared command implementation asks of Velocity, for the commands of one [plugin].
 *
 * A proxy has no thread that owns a source: a command starts where Velocity calls it, which is the
 * executor of the plugin that its node names, and resumes on the dispatcher of its owner.
 */
internal class VelocityCommandPlatform(
    private val plugin: Any,
) : CommandPlatform<CommandSource, CommandSource> {

    override fun senderOf(source: CommandSource): CommandSource = source

    override fun hasPermission(sender: CommandSource, permission: String): Boolean {
        return sender.hasPermission(permission)
    }

    override fun requestKey(source: CommandSource): Any {
        return (source as? Player)?.uniqueId ?: source.uuidOrNull() ?: source
    }

    override fun isOwned(source: CommandSource): Boolean = true

    override fun dispatcherOf(source: CommandSource, scope: CoroutineScope): CoroutineDispatcher? {
        return null
    }

    override fun failureMessageFor(source: CommandSource, message: Component): Component {
        if (source is Player) return message

        return CommandTranslations.render(message)
    }

    override fun toMessage(component: Component): Message {
        return VelocityBrigadierMessage.tooltip(component)
    }

    override fun report(source: CommandSource, failure: CommandSyntaxException) {
        val message = failure.rawMessage
        val component = if (message is ComponentLike) {
            message.asComponent()
        } else {
            Component.text(failure.message.orEmpty())
        }

        source.sendMessage(component.applyFallbackStyle(NamedTextColor.RED))
    }

    override fun nodeCommand(command: Command<CommandSource>): Command<CommandSource> {
        return VelocityBrigadierCommandWrapper.wrap(command, plugin)
    }
}
