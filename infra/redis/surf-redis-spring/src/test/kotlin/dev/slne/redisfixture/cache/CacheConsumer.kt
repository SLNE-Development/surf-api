package dev.slne.redisfixture.cache

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.cache.RedisSetIndexes
import kotlinx.serialization.Serializable
import org.springframework.stereotype.Component
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Serializable
data class Clan(val id: String, val owner: String)

class ClanIndexes : RedisSetIndexes<Clan>() {
    val byOwner by indexOne(valueOf = { clan -> clan.owner })
}

/**
 * An application component that creates one cache per scenario of the negative-caching tests.
 */
@Component
class CacheConsumer(redis: RedisApi) {

    val colonNamespace = redis.createSimpleRedisCache<String, String>(
        namespace = "clans:eu",
        ttl = 5.minutes,
        negativeTtl = 5.minutes,
    )

    val underscoreNamespace = redis.createSimpleRedisCache<String, String>(
        namespace = "clans_eu",
        ttl = 5.minutes,
        negativeTtl = 5.minutes,
    )

    val expiringNegatives = redis.createSimpleRedisCache<String, String>(
        namespace = "expiring-negatives",
        ttl = 5.minutes,
        negativeTtl = 1.seconds,
    )

    val noNegatives = redis.createSimpleRedisCache<String, String>(
        namespace = "no-negatives",
        ttl = 5.minutes,
        negativeTtl = null,
    )

    val indexes = ClanIndexes()

    val clans = redis.createSimpleSetRedisCache<Clan>(
        namespace = "clans",
        ttl = 5.minutes,
        negativeTtl = 5.minutes,
        idOf = { clan -> clan.id },
        indexes = indexes,
    )

    val noNegativeClans = redis.createSimpleSetRedisCache<Clan>(
        namespace = "no-negative-clans",
        ttl = 5.minutes,
        negativeTtl = null,
        idOf = { clan -> clan.id },
        indexes = indexes,
    )
}
