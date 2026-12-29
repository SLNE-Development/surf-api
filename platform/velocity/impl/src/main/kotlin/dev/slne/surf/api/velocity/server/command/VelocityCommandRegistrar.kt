package dev.slne.surf.api.velocity.server.command

import com.velocitypowered.api.command.BrigadierCommand
import com.velocitypowered.api.command.CommandSource
import com.velocitypowered.api.proxy.ProxyServer
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.impl.CommandCompiler
import dev.slne.surf.api.command.impl.execution.CommandExecution
import dev.slne.surf.api.command.impl.registration.CommandLabels
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.command.impl.suggestion.SuggestionRequests
import dev.slne.surf.api.common.util.logger
import kotlinx.coroutines.CoroutineScope
import org.springframework.stereotype.Component
import java.util.*

/**
 * Returns the labels of the proxy's one dispatcher, which ignores their case.
 */
internal fun velocityCommandLabels(): CommandLabels {
    return CommandLabels { label -> label.lowercase(Locale.ENGLISH) }
}

/**
 * Returns the command registry of the owner [ownerName], whose commands run in [scope].
 *
 * @param labels the one instance that the registries of all owners share
 */
internal fun velocityCommandRegistry(
    ownerName: String,
    scope: CoroutineScope,
    labels: CommandLabels,
): OwnedCommandRegistry<CommandSource> {
    return OwnedCommandRegistry(
        owner = CommandOwner(ownerName, scope),
        senderType = CommandSource::class.java,
        labels = labels,
    )
}

/**
 * Registers the commands of the DSL of every owner with the proxy's command manager.
 *
 * An owner hands its registry over once its enable succeeded. The nodes of a command are built
 * once, and its registration names no plugin: Velocity would copy the nodes then and replace those
 * that guard suggestions. Each executor names its plugin instead.
 */
@Component
internal class VelocityCommandRegistrar(private val server: ProxyServer) {

    /**
     * The pending suggestion requests of all commands.
     */
    val requests = SuggestionRequests()

    private val log = logger()

    /**
     * Completes [registry] and registers its commands, which run on the executor of [plugin]. A
     * command that cannot be registered is logged and leaves the others.
     */
    fun publish(plugin: Any, registry: OwnedCommandRegistry<CommandSource>) {
        val platform = VelocityCommandPlatform(plugin)
        val compiler = CommandCompiler(
            platform = platform,
            invoker = CommandExecution(platform),
            owner = registry.owner,
            requests = requests,
        )

        for (command in registry.complete()) {
            try {
                register(compiler, command, registry.owner.name)
            } catch (exception: Exception) {
                log.atSevere()
                    .withCause(exception)
                    .log("Failed to register /%s of %s", command.name, registry.owner.name)
            }
        }
    }

    private fun register(
        compiler: CommandCompiler<CommandSource, CommandSource>,
        command: SurfCommand<CommandSource>,
        ownerName: String,
    ) {
        // Velocity copies the node for each alias, so the literals of the aliases are not needed.
        val node = compiler.compile(command).first()
        val commandManager = server.commandManager

        for (label in command.definition.root.names) {
            if (!commandManager.hasCommand(label)) continue

            log.atWarning()
                .log("/%s of %s replaces the command '%s'.", command.name, ownerName, label)
        }

        val meta = commandManager.metaBuilder(command.name)
            .aliases(*command.aliases.toTypedArray())
            .build()
        commandManager.register(meta, BrigadierCommand(node))
    }
}
