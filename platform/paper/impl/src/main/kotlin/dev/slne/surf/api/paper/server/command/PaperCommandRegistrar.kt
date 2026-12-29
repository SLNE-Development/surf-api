package dev.slne.surf.api.paper.server.command

import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.impl.CommandCompiler
import dev.slne.surf.api.command.impl.execution.CommandExecution
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.command.impl.suggestion.SuggestionRequests
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.paper.nms.common.CommandSourceMessenger
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.plugin.configuration.PluginMeta
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.bukkit.Server
import org.bukkit.command.CommandSender
import org.bukkit.plugin.Plugin
import org.springframework.stereotype.Component
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Gives Paper the commands of the DSL of every owner.
 *
 * An owner hands its registry over once its enable succeeded. Paper asks for the commands in its
 * `COMMANDS` event, after all plugins are enabled and after every datapack reload. Each event gets
 * new nodes, because a native argument type holds the registries of one datapack load.
 */
@Component
internal class PaperCommandRegistrar(server: Server, messenger: CommandSourceMessenger) {

    /**
     * The pending suggestion requests of all commands.
     */
    val requests = SuggestionRequests()

    private val platform = PaperCommandPlatform(server, messenger)
    private val invoker = CommandExecution(platform)
    private val owners = CopyOnWriteArrayList<PublishedCommands>()
    private val log = logger()

    /**
     * Adds the handler of the `COMMANDS` event for [plugin], surf-api's own, which has to be in
     * its `onEnable`.
     */
    fun listen(plugin: Plugin) {
        plugin.lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            register(event.registrar())
        }
    }

    /**
     * Completes [registry] and gives its commands to every following `COMMANDS` event, under the
     * namespace of [plugin].
     */
    fun publish(plugin: PluginMeta, registry: OwnedCommandRegistry<CommandSender>) {
        val commands = registry.complete()
        if (commands.isEmpty()) return

        val compiler = CommandCompiler(platform, invoker, registry.owner, requests)
        owners += PublishedCommands(plugin, compiler, commands)
    }

    /**
     * Compiles the published commands and registers them with [commands]. A command that Paper
     * rejects is logged and leaves the others.
     */
    fun register(commands: Commands) {
        for (owner in owners) {
            for (command in owner.commands) {
                try {
                    register(commands, owner, command)
                } catch (exception: Exception) {
                    log.atSevere()
                        .withCause(exception)
                        .log("Failed to register /%s of %s", command.name, owner.plugin.name)
                }
            }
        }
    }

    private fun register(
        commands: Commands,
        owner: PublishedCommands,
        command: SurfCommand<CommandSender>,
    ) {
        // Paper copies the node for each alias, so the literals of the aliases are not needed.
        val node = owner.compiler.compile(command).first()
        val granted = commands.register(
            owner.plugin,
            node,
            command.definition.description,
            command.aliases,
        )

        for (label in command.definition.root.names) {
            if (label in granted) continue

            log.atWarning()
                .log(
                    "Paper did not register the label '%s' of /%s of %s; another command has it.",
                    label,
                    command.name,
                    owner.plugin.name,
                )
        }
    }

    /**
     * The commands of one owner, compiled by a compiler of its own.
     */
    private class PublishedCommands(
        val plugin: PluginMeta,
        val compiler: CommandCompiler<CommandSourceStack, CommandSender>,
        val commands: List<SurfCommand<CommandSender>>,
    )
}
