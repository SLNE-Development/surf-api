package dev.slne.surf.api.paper.placeholder

import dev.slne.surf.api.spring.SurfApiBean
import org.jetbrains.annotations.ApiStatus

/**
 * Registers placeholder expansions built by hand.
 *
 * Classes annotated with [PlaceholderExpansion] need no call here; surf-api registers them with
 * their plugin. A registration reaches every supported placeholder plugin that is installed;
 * without one, it only reserves the identifier. A PlaceholderAPI that was disabled while the
 * server runs counts as not installed.
 *
 * Identifiers are unique across every registered expansion, ignoring case. An expansion registered
 * before surf-api enables reaches the placeholder plugins when surf-api enables, and every
 * expansion still registered is removed from them when surf-api disables. surf-api does not
 * unregister them when the registering plugin disables, so that plugin calls [unregister] itself.
 *
 * PlaceholderAPI fires a synchronous Bukkit event on registration, so call [register] and
 * [unregister] on the main thread.
 */
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfPlaceholderHook {

    /**
     * Registers [expansion] under its identifier.
     *
     * @param expansion the expansion to register
     * @throws IllegalArgumentException if an expansion with the same identifier is registered
     * @throws IllegalStateException if a placeholder plugin rejects the expansion; it is not
     * registered then
     */
    fun register(expansion: ManualPlaceholderExpansion)

    /**
     * Unregisters [expansion]; does nothing if this instance is not registered.
     *
     * @param expansion the expansion to unregister
     */
    fun unregister(expansion: ManualPlaceholderExpansion)
}
