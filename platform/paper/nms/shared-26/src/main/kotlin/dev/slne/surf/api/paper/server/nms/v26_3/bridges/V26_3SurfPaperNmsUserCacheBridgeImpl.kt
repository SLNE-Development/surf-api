package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsUserCacheBridge
import dev.slne.surf.api.paper.nms.common.NmsComponent
import dev.slne.surf.api.paper.server.nms.v26_3.reflection.V26_3NmsReflections
import net.minecraft.server.MinecraftServer
import net.minecraft.server.players.CachedUserNameToIdResolver
import java.util.*

@NmsUseWithCaution
@Suppress("ClassName")
@NmsComponent
class V26_3SurfPaperNmsUserCacheBridgeImpl : SurfPaperNmsUserCacheBridge {

    override fun cachedNames(): Collection<String> = namesIn(serverUserCache())

    override fun uuidOf(name: String): UUID? = uuidIn(serverUserCache(), name)

    override fun contains(uuid: UUID): Boolean = holds(serverUserCache(), uuid)

    internal fun namesIn(cache: CachedUserNameToIdResolver): List<String> {
        val now = Date()

        return V26_3NmsReflections.getUserCacheEntries(cache).values
            .filterNot { entry -> isExpired(entry, now) }
            .map { entry -> V26_3NmsReflections.getUserCacheNameAndId(entry).name }
    }

    internal fun uuidIn(cache: CachedUserNameToIdResolver, name: String): UUID? {
        val key = name.lowercase(Locale.ROOT)
        val entry = V26_3NmsReflections.getUserCacheEntries(cache)[key]
        if (entry == null || isExpired(entry, Date())) return null

        return V26_3NmsReflections.getUserCacheNameAndId(entry).id
    }

    internal fun holds(cache: CachedUserNameToIdResolver, uuid: UUID): Boolean {
        val now = Date()

        return V26_3NmsReflections.getUserCacheEntries(cache).values.any { entry ->
            V26_3NmsReflections.getUserCacheNameAndId(entry).id == uuid && !isExpired(entry, now)
        }
    }

    private fun serverUserCache(): CachedUserNameToIdResolver {
        return MinecraftServer.getServer().services().nameToIdCache() as CachedUserNameToIdResolver
    }

    private fun isExpired(entry: Any, now: Date): Boolean {
        return !now.before(V26_3NmsReflections.getUserCacheExpirationDate(entry))
    }
}
