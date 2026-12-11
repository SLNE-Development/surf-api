package dev.slne.surf.api.core.permission

import dev.slne.surf.api.spring.SurfContexts

/**
 * Declares the permission nodes of a plugin and registers them with the platform.
 *
 * One registry compiles on Paper, Minestom and Velocity. Subclass it as an `object` and declare
 * each node as a property:
 *
 * ```
 * object LobbyPermissions : PermissionRegistry() {
 *     val BUILD = create("lobby.build")
 *     val FLY = create(
 *         "lobby.fly",
 *         PermissionDefault.TRUE,
 *         description = "Allows flying in the lobby",
 *     )
 * }
 * ```
 *
 * Paper registers each node as a Bukkit permission; Minestom and Velocity have no permission
 * registry and register nothing. The node is registered when [create] runs, so the object may
 * only be touched once surf-api's runtime has loaded, not in a Paper bootstrapper or a bootstrap
 * component.
 */
abstract class PermissionRegistry {

    /**
     * Registers [permission] and returns it.
     *
     * Creating a node that is already registered, by this registry, another registry, another
     * plugin or the plugin file, returns it without changing the registered node.
     *
     * @param permission the node, for example `lobby.build`
     * @param default who holds the node while no permission plugin decides
     * @param description the description of the node, or `null` for none
     * @return [permission]
     * @throws IllegalStateException if surf-api's runtime has not loaded yet
     */
    fun create(
        permission: String,
        default: PermissionDefault = PermissionDefault.OP,
        description: String? = null,
    ): String {
        check(SurfContexts.rootOrNull != null) {
            "PermissionRegistry was used before surf-api's runtime loaded, for example in the " +
                "bootstrap phase"
        }

        PermissionRegistrar.instance.register(permission, default, description)

        return permission
    }
}
