package dev.slne.surf.redis.internal

import dev.slne.surf.redis.util.InternalRedisAPI
import org.jetbrains.annotations.Blocking
import org.redisson.Redisson
import org.redisson.api.RedissonClient
import org.redisson.config.Config

@InternalRedisAPI
interface RedissonConnector {

    @Blocking
    fun connect(config: Config): RedissonClient

    @InternalRedisAPI
    companion object {
        val DEFAULT: RedissonConnector = object : RedissonConnector {
            override fun connect(config: Config): RedissonClient = Redisson.create(config)
        }
    }
}
