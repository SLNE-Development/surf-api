package dev.slne.surf.api.redis

import dev.slne.surf.api.spring.SurfLifecycle
import dev.slne.surf.redis.ManagedRedisApi
import dev.slne.surf.redis.RedisInstance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.beans.factory.getBean
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Stops the process-wide Redis networking when surf-api shuts down.
 *
 * A bean of the root context. Its `onDisable` runs after the `onDisable` of every other bean of the
 * root context and after every plugin context closed and disconnected its `RedisApi`. It stops the
 * networking only if the lazy [RedisInstance] bean was ever created.
 *
 * A root context that hosts an application holds that application's managed `RedisApi` itself. The
 * context would disconnect it only when it closes, after the networking stopped, so `onDisable`
 * disconnects it first, if it was ever created.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
internal class RedisNetworking(
    private val beanFactory: ConfigurableListableBeanFactory,
) : SurfLifecycle {

    override suspend fun onDisable() {
        try {
            disconnectHostedRedisApi()
        } finally {
            stopNetworking()
        }
    }

    private suspend fun disconnectHostedRedisApi() {
        if (!beanFactory.containsSingleton(REDIS_API_BEAN)) return

        val redisApi = beanFactory.getBean<ManagedRedisApi>(REDIS_API_BEAN)
        withContext(Dispatchers.IO) {
            redisApi.disconnect()
        }
    }

    private suspend fun stopNetworking() {
        if (!beanFactory.containsSingleton(REDIS_INSTANCE_BEAN)) return

        val instance = beanFactory.getBean<RedisInstance>(REDIS_INSTANCE_BEAN)
        withContext(Dispatchers.IO) {
            instance.disable()
        }
    }
}
