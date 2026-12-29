package dev.slne.surf.api.core.server.util

import com.github.benmanes.caffeine.cache.Caffeine
import com.github.retrooper.packetevents.protocol.player.TextureProperty
import com.google.gson.JsonParser
import com.sksamuel.aedile.core.asLoadingCache
import com.sksamuel.aedile.core.expireAfterWrite
import kotlinx.coroutines.ExperimentalCoroutinesApi
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.util.*
import kotlin.time.Duration.Companion.minutes

/**
 * Fetches signed player skins from Mojang and caches them for 10 minutes.
 *
 * The system property `minecraft.api.session.host`, which Minecraft's authlib defines, replaces the
 * Mojang host. It is read once, on first use.
 */
object PlayerSkinFetcher {
    private val SESSION_HOST =
        System.getProperty("minecraft.api.session.host", "https://sessionserver.mojang.com")
    private val client = OkHttpClient.Builder().build()
    private val SKIN_CACHE =
        Caffeine.newBuilder()
            .expireAfterWrite(10.minutes)
            .asLoadingCache<UUID, List<TextureProperty>> { fetchSkin0(it) }

    suspend fun fetchSkin(playerUuid: UUID) = SKIN_CACHE.get(playerUuid)

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun fetchSkin0(uuid: UUID): List<TextureProperty> {
        val request = Request.Builder()
            .url("$SESSION_HOST/session/minecraft/profile/$uuid?unsigned=false")
            .build()

        client.newCall(request).executeAsync().use { response ->
            val responseString = response.body.string()
            val jsonObject = JsonParser.parseString(responseString).getAsJsonObject()
            val properties = jsonObject.get("properties").getAsJsonArray()
            return properties.asSequence()
                .map { it.getAsJsonObject() }
                .map {
                    TextureProperty(
                        it.get("name").asString,
                        it.get("value").asString,
                        it.get("signature")?.asString
                    )
                }
                .toList()
        }
    }
}
