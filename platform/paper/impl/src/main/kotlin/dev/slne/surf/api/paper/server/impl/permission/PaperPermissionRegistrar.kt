package dev.slne.surf.api.paper.server.impl.permission

import dev.slne.surf.api.core.permission.PermissionDefault
import dev.slne.surf.api.core.permission.PermissionRegistrar
import org.bukkit.Bukkit
import org.bukkit.permissions.Permission
import org.springframework.stereotype.Component
import org.bukkit.permissions.PermissionDefault as BukkitPermissionDefault

/**
 * Registers permission nodes as Bukkit permissions with the plugin manager.
 *
 * A node the plugin manager already holds is left as registered, whoever registered it, so the
 * first registration decides its default and description.
 */
@Component
internal class PaperPermissionRegistrar : PermissionRegistrar {

    override fun register(node: String, default: PermissionDefault, description: String?) {
        synchronized(this) {
            val pluginManager = Bukkit.getPluginManager()

            if (pluginManager.getPermission(node) == null) {
                pluginManager.addPermission(Permission(node, description, default.toBukkit()))
            }
        }
    }

    private fun PermissionDefault.toBukkit(): BukkitPermissionDefault {
        return when (this) {
            PermissionDefault.TRUE -> BukkitPermissionDefault.TRUE
            PermissionDefault.FALSE -> BukkitPermissionDefault.FALSE
            PermissionDefault.OP -> BukkitPermissionDefault.OP
            PermissionDefault.NOT_OP -> BukkitPermissionDefault.NOT_OP
        }
    }
}
