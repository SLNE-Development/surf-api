package dev.slne.surf.api.minestom.server.impl.command

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.minestom.command.CommandAPI
import dev.slne.surf.api.minestom.extension.CommandManager
import dev.slne.surf.api.minestom.server.impl.command.surf.MinestomCommandRegistrar
import net.minestom.server.event.Event
import net.minestom.server.event.EventNode
import net.minestom.server.utils.callback.CommandCallback

/**
 * Installs and removes the command handling of surf-api on Minestom: the CommandAPI and the
 * commands of the DSL.
 *
 * Dispatch and declaration merging depend on `CommandManagerMixin`, so the server must run with the
 * surf Mixin agent. [start] and [stop] are not thread-safe and belong to the server lifecycle.
 */
internal class MinestomCommandAPIService {
    private val ownership = MinestomCommandOwnership()
    private var platform: MinestomCommandAPIPlatform? = null
    private var previousUnknownCommandCallback: CommandCallback? = null

    /**
     * Installs the platform, hands the commands of [commands] to the manager, registers tab
     * completion on [node] and replaces the manager's unknown command callback.
     *
     * @throws IllegalStateException if the service is already started
     */
    fun start(node: EventNode<Event>, commands: MinestomCommandRegistrar) {
        check(platform == null) { "Minestom CommandAPI is already installed" }

        CommandAPITranslations.register()

        // Process-wide, as in vanilla: failed parses while typing do not need a stack trace
        CommandSyntaxException.ENABLE_COMMAND_STACK_TRACES = false

        val previousActive = MinestomCommandAPIPlatform.active()
        val installed = MinestomCommandAPIPlatform(CommandManager, ownership)

        try {
            CommandAPI.installPlatform(installed)
        } catch (failure: Throwable) {
            try {
                MinestomCommandAPIPlatform.discard(installed, previousActive)
            } catch (discardFailure: Throwable) {
                failure.addSuppressed(discardFailure)
            }

            throw failure
        }

        platform = installed
        MinestomCommandRegistrar.active = commands

        previousUnknownCommandCallback = CommandManager.unknownCommandCallback
        MinestomSuggestionListener(ownership, commands).register(node)

        CommandManager.unknownCommandCallback = CommandCallback(CommandAPIHook::reportUnknown)
    }

    /**
     * Closes the platform and restores the unknown command callback that [start] replaced.
     *
     * Does nothing when the service is not started.
     */
    fun stop() {
        val installed = platform ?: return

        platform = null
        MinestomCommandRegistrar.active = null

        CommandManager.unknownCommandCallback = previousUnknownCommandCallback
        previousUnknownCommandCallback = null

        try {
            installed.close()
        } finally {
            CommandAPI.uninstallPlatform(installed)
        }
    }
}
