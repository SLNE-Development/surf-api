package dev.slne.surf.api.minestom.server.impl.command

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.minestom.command.CommandAPI
import dev.slne.surf.api.minestom.command.MinestomCommandSource
import dev.slne.surf.api.minestom.command.executor.GENERIC_COMMAND_FAILURE
import dev.slne.surf.api.minestom.server.impl.command.brigadier.reportSyntaxFailure
import dev.slne.surf.api.minestom.server.impl.command.brigadier.reportUnknownCommand
import dev.slne.surf.api.minestom.server.impl.command.surf.MinestomCommandRegistrar
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.minestom.server.MinecraftServer
import net.minestom.server.command.CommandSender
import net.minestom.server.command.builder.CommandResult
import net.minestom.server.entity.Player
import net.minestom.server.network.packet.server.play.DeclareCommandsPacket

/**
 * Static entry points through which `CommandManagerMixin` routes Minestom's command handling to the
 * CommandAPI and to the commands of the DSL.
 *
 * Every function resolves the active platform and registrar on each call and falls back to
 * Minestom's own behavior while none is active.
 */
@InternalSurfApi
object CommandAPIHook {

    /**
     * Whether [name] is a command label owned by the CommandAPI or by a command of the DSL.
     */
    @JvmStatic
    fun owns(name: String): Boolean {
        return ownership()?.contains(name) == true ||
                MinestomCommandRegistrar.active?.owns(name) == true
    }

    /**
     * Executes [input] through the Brigadier dispatcher that owns its command label, the one of the
     * CommandAPI or the one of the DSL.
     *
     * Returns `null` for any other input, which the manager then parses itself. A failure that
     * Brigadier receives is reported to [sender], a syntax failure in vanilla's layout, and yields
     * [CommandResult.Type.INVALID_SYNTAX]. Any other [Throwable] is logged, answered with a generic
     * failure message and yields [CommandResult.Type.CANCELLED].
     */
    @JvmStatic
    fun execute(sender: CommandSender, input: String): CommandResult? {
        val command = input.removePrefix("/")
        val commands = MinestomCommandRegistrar.active
        if (commands != null && commands.owns(command.substringBefore(' '))) {
            return resultOf(sender, command) {
                val result = commands.dispatch(MinestomCommandSource(sender), command)
                if (result == null) {
                    CommandResult.Type.INVALID_SYNTAX
                } else {
                    CommandResult.Type.SUCCESS
                }
            }
        }

        val ownership = ownership() ?: return null
        if (ownership.findInput(input) == null) return null

        return resultOf(sender, command) {
            try {
                CommandAPI.execute(sender, command)
                CommandResult.Type.SUCCESS
            } catch (failure: CommandSyntaxException) {
                reportSyntaxFailure(sender, command, failure)
                CommandResult.Type.INVALID_SYNTAX
            }
        }
    }

    /**
     * Returns [packet] with the commands of the CommandAPI and of the DSL merged in for [player].
     */
    @JvmStatic
    fun declare(packet: DeclareCommandsPacket, player: Player): DeclareCommandsPacket {
        val merged = MinestomCommandAPIPlatform.activeMerger()?.merge(packet, player) ?: packet

        return MinestomCommandRegistrar.active?.declare(merged, player) ?: merged
    }

    /**
     * Reports an input that no command registry resolved, in vanilla's layout.
     *
     * Installed as the manager's unknown command callback by [MinestomCommandAPIService].
     */
    fun reportUnknown(sender: CommandSender, input: String) {
        reportUnknownCommand(sender, input.removePrefix("/"))
    }

    private inline fun resultOf(
        sender: CommandSender,
        command: String,
        run: () -> CommandResult.Type,
    ): CommandResult {
        val type = try {
            run()
        } catch (failure: Throwable) {
            MinecraftServer.LOGGER.error("Command '{}' failed for {}", command, sender, failure)
            sender.sendMessage(GENERIC_COMMAND_FAILURE)
            CommandResult.Type.CANCELLED
        }

        return CommandResult.of(type, command)
    }

    private fun ownership(): MinestomCommandOwnership? {
        return MinestomCommandAPIPlatform.activeOwnership()
    }
}
