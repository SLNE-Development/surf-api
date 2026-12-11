package dev.slne.surf.api.core.server.impl.permission

import dev.slne.surf.api.core.permission.PermissionDefault
import dev.slne.surf.api.core.permission.PermissionRegistrar
import org.springframework.context.annotation.Fallback
import org.springframework.stereotype.Component

/**
 * Registers nothing, for every platform without a permission registry of its own.
 *
 * Minestom, Velocity and standalone have no registry to add nodes to. Paper's registrar takes
 * precedence over this fallback.
 */
@Component
@Fallback
internal class NoOpPermissionRegistrar : PermissionRegistrar {

    override fun register(node: String, default: PermissionDefault, description: String?) {}
}
