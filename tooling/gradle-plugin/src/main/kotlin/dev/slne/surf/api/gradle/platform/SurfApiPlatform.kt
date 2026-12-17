package dev.slne.surf.api.gradle.platform

import dev.slne.surf.api.gradle.generated.Constants
import org.jetbrains.kotlin.gradle.utils.API
import org.jetbrains.kotlin.gradle.utils.COMPILE_ONLY

/**
 * A surf-api platform and the dependencies the Gradle plugin adds for it.
 *
 * @property redisDependency what `withSurfRedis()` adds: the Redis api where the platform's runtime
 * ships the integration, the integration itself where the project has to carry it
 * @property redisScope the configuration that receives [redisDependency]
 */
internal enum class SurfApiPlatform(
    val dependency: String,
    val scope: String = COMPILE_ONLY,
    val redisDependency: String = REDIS_API,
    val redisScope: String = COMPILE_ONLY,
) {
    CORE("dev.slne.surf.api:surf-api-core:${Constants.SURF_API_VERSION}"),
    PAPER("dev.slne.surf.api:surf-api-paper:${Constants.SURF_API_VERSION}"),
    VELOCITY("dev.slne.surf.api:surf-api-velocity:${Constants.SURF_API_VERSION}"),
    MINESTOM("dev.slne.surf.api:surf-api-minestom:${Constants.SURF_API_VERSION}"),
    MINESTOM_SERVER(
        "dev.slne.surf.api:surf-api-minestom-server:${Constants.SURF_API_VERSION}",
        "implementation",
    ),
    STANDALONE(
        dependency = "dev.slne.surf.api:surf-api-standalone:${Constants.SURF_API_VERSION}",
        scope = API,
        redisDependency = "dev.slne.surf.api:surf-api-redis-spring:${Constants.SURF_API_VERSION}",
        redisScope = API,
    ),
}

private const val REDIS_API = "dev.slne.surf.api:surf-api-redis-api:${Constants.SURF_API_VERSION}"
