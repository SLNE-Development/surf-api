package dev.slne.surf.microservice.runtime.command

import com.mojang.brigadier.Message
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.impl.CommandPlatform
import dev.slne.surf.api.command.internal.ComponentMessage
import dev.slne.surf.microservice.api.command.MicroserviceCommandSender
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.format.NamedTextColor

/**
 * What the shared command implementation asks of a microservice. The source of a node is the sender
 * itself, a [CommandLine].
 *
 * No thread owns a sender: a command starts on the thread that receives its line.
 */
internal object MicroserviceCommandPlatform :
    CommandPlatform<MicroserviceCommandSender, MicroserviceCommandSender> {
    override fun senderOf(source: MicroserviceCommandSender): MicroserviceCommandSender = source

    override fun hasPermission(sender: MicroserviceCommandSender, permission: String): Boolean {
        return sender.hasPermission(permission)
    }

    override fun requestKey(source: MicroserviceCommandSender): Any = source

    override fun isOwned(source: MicroserviceCommandSender): Boolean = true

    override fun dispatcherOf(
        source: MicroserviceCommandSender,
        scope: CoroutineScope,
    ): CoroutineDispatcher? {
        return null
    }

    override fun toMessage(component: Component): Message {
        return ComponentMessage(component)
    }

    override fun report(source: MicroserviceCommandSender, failure: CommandSyntaxException) {
        val raw = failure.rawMessage
        val message = (raw as? ComponentLike)?.asComponent() ?: Component.text(raw.string)
        val context = failure.context
        val shown = if (context == null) {
            message
        } else {
            Component.textOfChildren(message, Component.newline(), Component.text(context))
        }

        (source as CommandLine).sendFailure(shown.colorIfAbsent(NamedTextColor.RED))
    }
}
