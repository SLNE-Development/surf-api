package dev.slne.surf.redis.util

import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.LoadingCache
import dev.slne.surf.redis.RedisApi
import org.redisson.api.RScript
import org.redisson.client.RedisNoScriptException
import org.redisson.client.codec.StringCodec
import reactor.core.publisher.Mono
import reactor.util.retry.Retry
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

class LuaScriptExecutor private constructor(
    private val api: RedisApi,
    private val registry: LuaScriptRegistry,
) {

    private val scriptShas = ConcurrentHashMap<String, Mono<String>>()
    private val script by lazy { api.rawRedissonReactive.getScript(StringCodec.INSTANCE) }

    private fun getSha(id: String): Mono<String> {
        return scriptShas.computeIfAbsent(id) {
            Mono.defer { script.scriptLoad(registry.get(id)) }.cache(
                { Duration.ofMillis(Long.MAX_VALUE) },
                { Duration.ZERO },
                { Duration.ZERO },
            )
        }
    }

    fun <R : Any> execute(
        id: String,
        mode: RScript.Mode,
        returnType: RScript.ReturnType,
        keys: List<Any>,
        vararg values: Any,
        tries: Int = 3,
    ): Mono<R> {
        return Mono.defer { getSha(id) }
            .flatMap { sha -> script.evalSha<R>(mode, sha, returnType, keys, *values) }
            .doOnError(RedisNoScriptException::class.java) { scriptShas.remove(id) }
            .retryWhen(
                Retry.max(tries.toLong())
                    .filter { it is RedisNoScriptException },
            )
    }

    companion object {
        /**
         * A cache that maps a Redis API instance to a nested cache, which links LuaScriptRegistry
         * objects to their corresponding LuaScriptExecutor instances. The outer cache is keyed by
         * `RedisApi`, while the inner cache is keyed by `LuaScriptRegistry`. Both caches use weak
         * references for their key storage. This design ensures efficient memory usage and avoids
         * retaining unnecessary references to keys.
         */
        private val byApi = Caffeine.newBuilder()
            .weakKeys()
            .weakValues()
            .build<RedisApi, LoadingCache<LuaScriptRegistry, LuaScriptExecutor>> { api ->
                Caffeine.newBuilder()
                    .weakKeys()
                    .weakValues()
                    .build { registry ->
                        LuaScriptExecutor(api, registry)
                    }
            }

        fun getInstance(api: RedisApi, registry: LuaScriptRegistry): LuaScriptExecutor {
            return byApi.get(api).get(registry)
        }
    }
}
