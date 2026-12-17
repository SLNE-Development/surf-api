package dev.slne.surf.api.minestom.server.impl.command

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.minestom.command.CommandAPI
import dev.slne.surf.api.minestom.command.executor.GENERIC_COMMAND_FAILURE
import dev.slne.surf.api.minestom.server.impl.command.brigadier.reportSyntaxFailure
import dev.slne.surf.api.minestom.server.impl.command.brigadier.reportUnknownCommand
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.minestom.server.MinecraftServer
import net.minestom.server.command.CommandSender
import net.minestom.server.command.builder.CommandResult
import net.minestom.server.entity.Player
import net.minestom.server.network.packet.server.play.DeclareCommandsPacket

/**
 * Static entry points through which `CommandManagerMixin` routes Minestom's command handling to the
 * CommandAPI.
 *
 * Every function resolves the active platform on each call and falls back to Minestom's own
 * behavior while none is active.
 */
@InternalSurfApi
object CommandAPIHook {

    /**
     * Whether [name] is a command label owned by the CommandAPI.
     */
    @JvmStatic
    fun owns(name: String): Boolean = ownership()?.contains(name) == true

    /**
     * Executes [input] through the Brigadier dispatcher when its command label is owned by the
     * CommandAPI.
     *
     * Returns `null` for any other input, which the manager then parses itself. A syntax failure is
     * reported to [sender] in vanilla's layout and yields [CommandResult.Type.INVALID_SYNTAX]. Any
     * other [Throwable] is logged, answered with a generic failure message and yields
     * [CommandResult.Type.CANCELLED].
     */
    @JvmStatic
    fun execute(sender: CommandSender, input: String): CommandResult? {
        val ownership = ownership() ?: return null
        if (ownership.findInput(input) == null) return null

        val command = input.removePrefix("/")

        return try {
            CommandAPI.execute(sender, command)
            CommandResult.of(CommandResult.Type.SUCCESS, command)
        } catch (failure: CommandSyntaxException) {
            reportSyntaxFailure(sender, command, failure)
            CommandResult.of(CommandResult.Type.INVALID_SYNTAX, command)
        } catch (failure: Throwable) {
            MinecraftServer.LOGGER.error("Command '{}' failed for {}", command, sender, failure)
            sender.sendMessage(GENERIC_COMMAND_FAILURE)
            CommandResult.of(CommandResult.Type.CANCELLED, command)
        }
    }

    /**
     * Returns [packet] with the CommandAPI's commands merged in for [player], or [packet] unchanged
     * while no platform is active.
     */
    @JvmStatic
    fun declare(packet: DeclareCommandsPacket, player: Player): DeclareCommandsPacket {
        return MinestomCommandAPIPlatform.activeMerger()?.merge(packet, player) ?: packet
    }

    /**
     * Reports an input that no command registry resolved, in vanilla's layout.
     *
     * Installed as the manager's unknown command callback by [MinestomCommandAPIService].
     */
    fun reportUnknown(sender: CommandSender, input: String) {
        reportUnknownCommand(sender, input.removePrefix("/"))
    }

    private fun ownership(): MinestomCommandOwnership? {
        return MinestomCommandAPIPlatform.activeOwnership()
    }
}
