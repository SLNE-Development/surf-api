package dev.slne.surf.api.command.impl

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience

/**
 * What the shared command implementation asks of a platform. Any thread may call it.
 *
 * @param Source the source type of the platform's Brigadier nodes
 * @param S the sender type of the platform
 */
@InternalSurfApi
interface CommandPlatform<Source, S : Audience> {
    /**
     * Returns whose permissions and requirements count for [source].
     */
    fun senderOf(source: Source): S

    fun hasPermission(sender: S, permission: String): Boolean
}
