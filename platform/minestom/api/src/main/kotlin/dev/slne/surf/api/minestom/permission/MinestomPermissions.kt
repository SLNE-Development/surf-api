package dev.slne.surf.api.minestom.permission

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.util.TriState
import net.minestom.server.command.CommandSender
import net.minestom.server.command.ConsoleSender
import net.minestom.server.command.ServerSender
import net.minestom.server.entity.Player

/**
 * Resolves whether a player holds a permission.
 *
 * Minestom has no permission system of its own, so the server installs one, e.g. through
 * `withLuckPerms()`.
 */
fun interface PermissionProvider {

    /**
     * Returns the value of [permission] for [player], or [TriState.NOT_SET] when it is undefined.
     */
    fun permissionValue(player: Player, permission: String): TriState
}

/**
 * The permission provider every surf feature asks, e.g. the CommandAPI for its requirements.
 *
 * Without an installed provider, players hold no permissions at all. Plugin code asks through the
 * extensions [hasPermission] and [permissionValue] of [CommandSender].
 */
@InternalSurfApi
object MinestomPermissions {

    private val NONE = PermissionProvider { _, _ -> TriState.NOT_SET }

    @Volatile
    var provider: PermissionProvider = NONE
        private set

    /**
     * Installs [provider], or removes the installed one when `null`.
     */
    fun installProvider(provider: PermissionProvider?) {
        this.provider = provider ?: NONE
    }

    /**
     * Resolves the value of [permission] for [sender].
     *
     * The console and the server sender always resolve to [TriState.TRUE]; players resolve through
     * the installed [provider]; any other sender resolves to [TriState.NOT_SET].
     */
    fun permissionValue(sender: CommandSender, permission: String): TriState {
        return when (sender) {
            is ConsoleSender, is ServerSender -> TriState.TRUE
            is Player -> provider.permissionValue(sender, permission)
            else -> TriState.NOT_SET
        }
    }

    /**
     * Whether [permission] resolves to [TriState.TRUE] for [sender].
     */
    fun hasPermission(sender: CommandSender, permission: String): Boolean {
        return permissionValue(sender, permission) == TriState.TRUE
    }
}

/**
 * Whether this sender holds [permission].
 *
 * The console and the server sender hold every permission.
 */
fun CommandSender.hasPermission(permission: String): Boolean {
    return MinestomPermissions.hasPermission(this, permission)
}

/**
 * The value of [permission] for this sender.
 */
fun CommandSender.permissionValue(permission: String): TriState {
    return MinestomPermissions.permissionValue(this, permission)
}
