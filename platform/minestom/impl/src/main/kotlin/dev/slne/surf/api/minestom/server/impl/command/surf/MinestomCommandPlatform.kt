package dev.slne.surf.api.minestom.server.impl.command.surf

import com.mojang.brigadier.Message
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.impl.CommandPlatform
import dev.slne.surf.api.command.impl.CommandTranslations
import dev.slne.surf.api.minestom.command.MinestomCommandSource
import dev.slne.surf.api.minestom.command.exception.ComponentMessage
import dev.slne.surf.api.minestom.permission.hasPermission
import dev.slne.surf.api.minestom.server.impl.command.brigadier.formattedComponentOrNull
import dev.slne.surf.api.minestom.server.impl.command.brigadier.sendTranslated
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.minestom.server.command.CommandSender
import net.minestom.server.entity.Player

/**
 * What the shared command implementation asks of Minestom.
 *
 * No thread owns a source: a command starts on the thread that receives its line and resumes on the
 * dispatcher of its owner.
 */
internal object MinestomCommandPlatform : CommandPlatform<MinestomCommandSource, CommandSender> {

    override fun senderOf(source: MinestomCommandSource): CommandSender = source.sender

    override fun hasPermission(sender: CommandSender, permission: String): Boolean {
        return sender.hasPermission(permission)
    }

    override fun requestKey(source: MinestomCommandSource): Any {
        val sender = source.sender

        return (sender as? Player)?.uuid ?: sender
    }

    override fun isOwned(source: MinestomCommandSource): Boolean = true

    override fun dispatcherOf(
        source: MinestomCommandSource,
        scope: CoroutineScope,
    ): CoroutineDispatcher? {
        return null
    }

    override fun messageFor(source: MinestomCommandSource, message: Component): Component {
        if (source.sender is Player) return message

        return CommandTranslations.render(message)
    }

    override fun toMessage(component: Component): Message {
        return ComponentMessage(component)
    }

    override fun report(source: MinestomCommandSource, failure: CommandSyntaxException) {
        val raw = failure.rawMessage
        val message = raw.formattedComponentOrNull() ?: Component.text(raw.string)

        source.sender.sendTranslated(message.colorIfAbsent(NamedTextColor.RED))
    }

    override fun reply(
        source: MinestomCommandSource,
        message: Component,
        toSender: (() -> Component)?,
    ) {
        val sender = source.sender
        val player = source.executor as? Player
        (player ?: sender).sendTranslated(message)

        if (toSender == null || player == null || player == sender) return

        sender.sendTranslated(toSender())
    }
}
