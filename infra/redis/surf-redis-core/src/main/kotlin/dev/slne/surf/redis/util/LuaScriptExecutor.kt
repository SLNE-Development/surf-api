package dev.slne.surf.redis.util

import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.LoadingCache
import dev.slne.surf.redis.RedisApi
import kotlinx.coroutines.*
import org.redisson.api.RScript
import org.redisson.client.RedisNoScriptException
import org.redisson.client.codec.StringCodec
import java.util.concurrent.ConcurrentHashMap

class LuaScriptExecutor private constructor(
    private val api: RedisApi,
    private val registry: LuaScriptRegistry,
) {

    private val scriptShas = ConcurrentHashMap<String, Deferred<String>>()
    private val script by lazy { api.rawRedisson.getScript(StringCodec.INSTANCE) }

    /**
     * Returns the load of the script [id], which all callers share, and starts one when none runs
     * or has succeeded.
     *
     * The load runs in [detachedScope], so a cancelled caller does not end it. The caller that
     * starts the load sends it before this returns. A successful load is kept; a failed one is
     * removed before its callers resume.
     */
    private fun loadOf(id: String): Deferred<String> {
        return scriptShas[id] ?: startLoad(id)
    }

    private fun startLoad(id: String): Deferred<String> {
        val load = CompletableDeferred<String>()
        val running = scriptShas.putIfAbsent(id, load)
        if (running != null) return running

        detachedScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                load.complete(script.scriptLoadAsync(registry.get(id)).awaitPresentReply())
            } catch (e: Throwable) {
                scriptShas.remove(id, load)
                load.completeExceptionally(e)
            }
        }

        return load
    }

    /**
     * Runs the script [id] by its SHA, which is loaded first when none is known.
     *
     * A `NOSCRIPT` answer drops the SHA that was sent, and the script is loaded and sent again, at
     * most [tries] times. A loaded script is sent on the calling thread before the call suspends. A
     * caller that is cancelled before the script is sent sends nothing; cancelling it later ends
     * only the wait, and Redis may still run the script.
     *
     * @return the reply of the script
     * @throws RedisNoScriptException if Redis still does not know the script after [tries] reloads
     * @throws NoSuchElementException if Redis sends no reply
     */
    suspend fun <R : Any> execute(
        id: String,
        mode: RScript.Mode,
        returnType: RScript.ReturnType,
        keys: List<Any>,
        vararg values: Any,
        tries: Int = 3,
    ): R {
        var reloads = 0

        while (true) {
            currentCoroutineContext().ensureActive()

            val load = loadOf(id)
            val sha = load.await()
            currentCoroutineContext().ensureActive()

            try {
                return script.evalShaAsync<R>(mode, sha, returnType, keys, *values)
                    .awaitPresentReply()
            } catch (e: RedisNoScriptException) {
                scriptShas.remove(id, load)

                if (reloads++ >= tries) throw e
            }
        }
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
