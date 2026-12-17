package dev.slne.surf.api.paper.command.util

import com.destroystokyo.paper.profile.PlayerProfile
import dev.jorel.commandapi.executors.CommandArguments
import kotlinx.coroutines.future.await
import java.util.concurrent.CompletableFuture

/**
 * Awaits the first profile of an asynchronous player profile argument.
 *
 * @return the first profile, or `null` when the argument is absent or resolved to no profile
 */
suspend fun CommandArguments.awaitAsyncPlayerProfileOrNull(nodeName: String): PlayerProfile? {
    val future = getUnchecked<CompletableFuture<List<PlayerProfile>>>(nodeName) ?: return null

    try {
        val profiles = future.await()

        return profiles.firstOrNull()
    } catch (e: RuntimeException) {
        throw e.cause ?: e
    }
}

/**
 * Awaits the first profile of a required asynchronous player profile argument.
 *
 * @throws IllegalStateException if the argument is absent or resolved to no profile
 */
suspend fun CommandArguments.awaitAsyncPlayerProfile(nodeName: String): PlayerProfile {
    return awaitAsyncPlayerProfileOrNull(nodeName) ?: error("Argument '$nodeName' has no profile")
}
