package dev.slne.surf.api.paper.nms.bridges

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.*

/**
 * The user cache of the server, which it saves as `usercache.json`.
 *
 * An entry expires a month after the server wrote it, and by then another account may hold the
 * name. An expired entry counts as absent. The functions read memory only, without a lock or a
 * request, and can be called from any thread.
 */
@InternalSurfApi
@NmsUseWithCaution
interface SurfPaperNmsUserCacheBridge {

    /**
     * Returns the names of the players in the cache.
     */
    fun cachedNames(): Collection<String>

    /**
     * Returns the UUID of the player named [name], ignoring case, or `null` if the cache holds no
     * such player.
     */
    fun uuidOf(name: String): UUID?

    /**
     * Whether the cache holds the player with [uuid].
     */
    operator fun contains(uuid: UUID): Boolean
}
