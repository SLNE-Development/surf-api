package dev.slne.surf.api.redis

import dev.slne.surf.api.spring.context.ContextContributor
import dev.slne.surf.api.spring.context.PluginDescriptor
import dev.slne.surf.redis.ManagedRedisApi
import dev.slne.surf.redis.RedisApi
import org.redisson.api.RedissonClient
import org.redisson.api.RedissonReactiveClient
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.beans.factory.getBean
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.stereotype.Component

internal const val REDIS_API_BEAN = "surfRedisApi"
internal const val REDISSON_CLIENT_BEAN = "surfRedissonClient"
internal const val REDISSON_REACTIVE_CLIENT_BEAN = "surfRedissonReactiveClient"
internal const val REDIS_CONNECTOR_BEAN = "surfRedisConnector"

/**
 * Gives every plugin context its Redis beans.
 *
 * - `RedisApi`, a [ManagedRedisApi] created by `ManagedRedisApi.create(pluginName,
 *   serializersModule)` when a bean first asks for it, where `serializersModule` merges the
 *   context's `SerializersModule` beans; disconnected when the context closes. It is a lazy
 *   fallback bean, so a plugin's own `RedisApi` bean wins. Its type is no `OwnedRedisApi`, so no
 *   bean injects it as one.
 * - `RedissonClient` and `RedissonReactiveClient`, lazy fallback beans that return the guarded
 *   views of the plugin's `RedisApi`, which forward once it is connected and fail with
 *   [IllegalStateException] before and after. The `RedisApi` is resolved by type, so it is the
 *   plugin's own bean when it declares one; creating a view creates it.
 * - A connector that connects the `RedisApi`, if one was created, right after the context
 *   refreshed and before any `onLoad` hook, see [RedisPluginContext].
 *
 * A plugin that never injects any of these never starts the Redis networking.
 *
 * A standalone application is hosted by surf-api's root context, and no platform entry point
 * installs [RedisPlatform] for it. Contributing to such a context installs the application's data
 * directory, so the Redis configuration is `redis/config.yml` below it. The context is recognized
 * by holding this contributor as a bean definition of its own, because it scanned surf-api's
 * package; a plugin context scans only its plugin, whatever its parent is.
 */
@Component
internal class RedisContextContributor : ContextContributor {

    /**
     * Registers the Redis beans of [plugin] in [context], and installs [RedisPlatform] if [context]
     * hosts an application.
     *
     * @throws IllegalStateException if [context] hosts an application that has no data directory
     */
    override fun contribute(context: AnnotationConfigApplicationContext, plugin: PluginDescriptor) {
        if (context.containsBeanDefinition(RedisContextContributor::class.java.name)) {
            installApplicationPlatform(plugin)
        }

        val redis = RedisPluginContext(context, plugin.name)

        context.registerBeanDefinition(REDIS_API_BEAN, redisApiDefinition(redis))
        context.registerBeanDefinition(
            REDISSON_CLIENT_BEAN,
            clientDefinition<RedissonClient>(context) { redisApi -> redisApi.redisson },
        )
        context.registerBeanDefinition(
            REDISSON_REACTIVE_CLIENT_BEAN,
            clientDefinition<RedissonReactiveClient>(context) { redisApi ->
                redisApi.redissonReactive
            },
        )
        context.registerBeanDefinition(REDIS_CONNECTOR_BEAN, connectorDefinition(redis))
    }

    private fun installApplicationPlatform(application: PluginDescriptor) {
        val dataDirectory = checkNotNull(application.dataDirectory) {
            "Application '${application.name}' has no data directory for the Redis configuration"
        }

        RedisPlatform.install(dataDirectory) { application.name }
    }

    private fun redisApiDefinition(redis: RedisPluginContext): RootBeanDefinition {
        return RootBeanDefinition(ManagedRedisApi::class.java).apply {
            isLazyInit = true
            isFallback = true
            setInstanceSupplier { redis.createApi() }
            destroyMethodName = "disconnect"
        }
    }

    private inline fun <reified T : Any> clientDefinition(
        context: AnnotationConfigApplicationContext,
        crossinline client: (RedisApi) -> T,
    ): RootBeanDefinition {
        return RootBeanDefinition(T::class.java).apply {
            isLazyInit = true
            isFallback = true
            setInstanceSupplier { client(context.getBean<RedisApi>()) }
        }
    }

    private fun connectorDefinition(redis: RedisPluginContext): RootBeanDefinition {
        return RootBeanDefinition(RedisConnector::class.java) { RedisConnector(redis) }
    }
}

/**
 * Connects the plugin's managed `RedisApi` once every singleton of the context exists, which is
 * inside the context's refresh.
 *
 * A failing connection fails the refresh, so the plugin does not load, and closing the context
 * releases what the instance held.
 */
internal class RedisConnector(private val redis: RedisPluginContext) : SmartInitializingSingleton {

    override fun afterSingletonsInstantiated() {
        redis.connectIfCreated()
    }
}
