package dev.slne.surf.microservice.runtime.spark

import me.lucko.spark.common.command.sender.CommandSender
import me.lucko.spark.lib.adventure.text.serializer.ansi.ANSIComponentSerializer
import net.kyori.adventure.text.Component
import java.util.*
import me.lucko.spark.lib.adventure.text.Component as SparkComponent

/**
 * Forwards spark messages to [send]. Holds every permission.
 *
 * spark relocates Adventure, so [send] gets a text component that holds the message with ANSI
 * colors.
 */
internal class MicroserviceSparkCommandSender(
    private val send: (Component) -> Unit,
) : CommandSender {
    override fun getName(): String = "microservice-console"

    override fun getUniqueId(): UUID? = null

    override fun sendMessage(message: SparkComponent) {
        val text = ANSIComponentSerializer.ansi().serialize(message)

        send(Component.text(text))
    }

    override fun hasPermission(permission: String): Boolean = true
}
