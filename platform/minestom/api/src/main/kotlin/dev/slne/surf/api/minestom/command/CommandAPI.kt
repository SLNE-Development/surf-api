package dev.slne.surf.api.minestom.command

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.minestom.command.exception.CommandFailureException
import dev.slne.surf.api.minestom.command.exception.CommandValidationException
import dev.slne.surf.api.minestom.command.internal.CommandAPIPlatform
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.Component
import net.minestom.server.command.CommandSender
import java.util.concurrent.atomic.AtomicReference

/**
 * Entry point for registering, unregistering and executing CommandAPI commands.
 *
 * The operations require the server platform, which is installed during server startup; earlier
 * calls throw [IllegalStateException].
 */
object CommandAPI {
    private val platform = AtomicReference<CommandAPIPlatform?>()

    @InternalSurfApi
    fun installPlatform(value: CommandAPIPlatform) {
        check(platform.compareAndSet(null, value)) {
            "The CommandAPI platform is already installed"
        }
    }

    @InternalSurfApi
    fun uninstallPlatform(value: CommandAPIPlatform) {
        platform.compareAndSet(value, null)
    }

    @InternalSurfApi
    fun register(definition: CommandDefinition, namespace: String?): RegisteredCommand {
        validateNamespace(namespace)

        return installedPlatform().register(definition, namespace)
    }

    /**
     * Unregisters the command that owns the label [name], together with its aliases and namespaced
     * labels.
     *
     * @return `false` when no CommandAPI command owns [name]
     */
    fun unregister(name: String): Boolean = installedPlatform().unregister(name)

    /**
     * Dispatches [input] as [sender] and returns the executed command's result value.
     *
     * [input] carries no leading slash. Callers that must not throw check ownership first.
     *
     * @throws CommandSyntaxException when the command is unknown, an argument is rejected, or input
     * remains after a complete syntax.
     */
    @Throws(CommandSyntaxException::class)
    fun execute(sender: CommandSender, input: String): Int {
        return installedPlatform().execute(
            sender,
            input,
        )
    }

    /**
     * Aborts the running command with a [CommandFailureException] whose message is the plain text
     * [message].
     */
    @Throws(CommandFailureException::class)
    fun failWithString(message: String): Nothing = failWithMessage(Component.text(message))

    /**
     * Aborts the running command with a [CommandFailureException] that carries [message] as its
     * component.
     */
    @Throws(CommandFailureException::class)
    fun failWithMessage(message: Component): Nothing = throw CommandFailureException(message)

    private fun installedPlatform(): CommandAPIPlatform {
        return checkNotNull(platform.get()) {
            "The CommandAPI platform has not been installed; register commands after server startup"
        }
    }

    private fun validateNamespace(namespace: String?) {
        if (namespace != null && !NAMESPACE_PATTERN.matches(namespace)) {
            throw CommandValidationException(
                "Command namespace '$namespace' must contain only lowercase letters, digits, '.', '_' or '-'",
            )
        }
    }

    private val NAMESPACE_PATTERN = Regex("[a-z0-9_.-]+")
}
