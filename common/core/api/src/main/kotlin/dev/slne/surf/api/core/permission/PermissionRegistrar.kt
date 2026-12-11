package dev.slne.surf.api.core.permission

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.surfBean

/**
 * Registers permission nodes with the platform's permission system.
 *
 * A bean of surf-api's root context. [PermissionRegistry] is its only caller. Paper registers
 * Bukkit permissions; every other platform registers nothing.
 */
@InternalSurfApi
interface PermissionRegistrar {

    /**
     * Registers [node] unless the platform already knows it.
     *
     * An existing node stays as it is, so the first registration decides its [default] and
     * [description].
     */
    fun register(node: String, default: PermissionDefault, description: String?)

    @InternalSurfApi
    companion object {

        @InternalSurfApi
        val instance by surfBean<PermissionRegistrar>()
    }
}
