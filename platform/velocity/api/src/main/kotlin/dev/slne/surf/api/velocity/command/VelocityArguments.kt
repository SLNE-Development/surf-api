package dev.slne.surf.api.velocity.command

import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.server.RegisteredServer
import dev.slne.surf.api.command.CommandArgumentType
import dev.slne.surf.api.command.argument.string
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.command.internal.dashedUuidOrNull
import dev.slne.surf.api.command.internal.failTranslated
import dev.slne.surf.api.command.map
import dev.slne.surf.api.command.suggestsWith
import dev.slne.surf.api.spring.SurfContexts
import net.kyori.adventure.audience.Audience
import org.springframework.beans.factory.getBean
import kotlin.jvm.optionals.getOrNull

/**
 * A player who is online on this proxy, given by name or by UUID. The case of a name is ignored,
 * and a UUID is read in its dashed form of 36 characters.
 *
 * The names of the online players are suggested. A name or a UUID that no online player has fails
 * the command.
 */
fun player(): CommandArgumentType<Audience, Player> {
    return word()
        .map(
            format = { player: Player -> player.username },
            mapper = { text ->
                val playerUuid = dashedUuidOrNull(text)
                val player = if (playerUuid != null) {
                    proxyServer().getPlayer(playerUuid)
                } else {
                    proxyServer().getPlayer(text)
                }

                player.getOrNull() ?: failTranslated(CommandFailureKey.UNKNOWN_PLAYER)
            },
        )
        .suggestsWith {
            for (player in proxyServer().allPlayers) {
                suggest(player.username)
            }
        }
}

/**
 * A backend server that the proxy knows, given by name, in quotes if the name is no word. Case is
 * ignored.
 *
 * The names of the servers are suggested. A name that no server has fails the command.
 */
fun server(): CommandArgumentType<Audience, RegisteredServer> {
    val name = string()
    val writeName = checkNotNull(name.format)

    return name
        .map(
            format = { server: RegisteredServer -> writeName(server.serverInfo.name) },
            mapper = { input ->
                proxyServer().getServer(input).getOrNull()
                    ?: failTranslated(CommandFailureKey.INVALID_VALUE, argumentInput)
            },
        )
        .suggestsWith {
            for (server in proxyServer().allServers) {
                suggest(writeName(server.serverInfo.name))
            }
        }
}

/**
 * Read when a command runs or suggests, so that a command can be defined before the proxy's beans
 * exist.
 */
private fun proxyServer(): ProxyServer {
    return SurfContexts.root.getBean<ProxyServer>()
}
