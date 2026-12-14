package dev.slne.redisfixture.consumer

import dev.slne.surf.redis.RedisApi
import org.springframework.beans.factory.DisposableBean
import org.springframework.stereotype.Component

/**
 * An application component that injects the [RedisApi] of surf-api's standalone root context and
 * records whether the [RedisApi] was still connected when the context destroyed this component.
 */
@Component
class RedisConsumer(val redis: RedisApi) : DisposableBean {

    @Volatile
    var isConnectedOnDestroy: Boolean? = null

    override fun destroy() {
        isConnectedOnDestroy = redis.isConnected()
    }
}
