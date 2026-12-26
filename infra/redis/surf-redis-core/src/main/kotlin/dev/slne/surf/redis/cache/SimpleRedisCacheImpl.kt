package dev.slne.surf.redis.cache

import com.github.benmanes.caffeine.cache.Caffeine
import com.sksamuel.aedile.core.expireAfterWrite
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.RedisComponentProvider
import dev.slne.surf.redis.sync.SyncStreamWakeupBus
import dev.slne.surf.redis.util.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.KSerializer
import org.redisson.api.RScript
import org.redisson.api.RStream
import org.redisson.api.stream.StreamMessageId
import reactor.core.publisher.Mono
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration
import org.redisson.client.codec.StringCodec.INSTANCE as StringCodec

class SimpleRedisCacheImpl<K : Any, V : Any>(
    private val namespace: String,
    private val serializer: KSerializer<V>,
    private val keyToString: (K) -> String = { it.toString() },
    private val ttl: Duration,
    private val negativeTtl: Duration?,
    private val api: RedisApi,
) : SimpleRedisCache<K, V>, DisposableAware(), ManagedRedisComponent {
    private companion object {
        private val log = logger()

        const val STREAM_FIELD_TYPE = "T"
        const val STREAM_FIELD_MSG = "M"

        private const val STREAM_SUFFIX = ":__stream__"
        private const val VERSION_KEY_SUFFIX = ":__version__"
        private const val IDS_KEY_SUFFIX = ":__ids__"
        private const val VALUE_KEY_INFIX = ":__val__:"
        private const val NULL_MARKER = "__NULL__"
        private const val MESSAGE_DELIMITER = '\u0000'
        private const val MAX_STREAM_LENGTH = 10_000
        private const val OP_ALL = "A"
        private const val OP_VAL = "V"

        private const val PUT_SCRIPT = "put"
        private const val PUT_NULL_SCRIPT = "put_null"
        private const val REMOVE_SCRIPT = "remove_by_id"
        private const val CLEAR_SCRIPT = "clear"
        private const val TOUCH_SCRIPT = "touch_value"

        private object LuaScripts : LuaScriptRegistry("lua/cache/simple") {
            init {
                load(PUT_SCRIPT)
                load(PUT_NULL_SCRIPT)
                load(REMOVE_SCRIPT)
                load(CLEAR_SCRIPT)
                load(TOUCH_SCRIPT)
            }
        }

        private fun requireNoNul(s: String, label: String) {
            require(!s.contains(MESSAGE_DELIMITER)) { "$label must not contain NUL character" }
        }
    }

    init {
        require(namespace.isNotBlank()) { "Namespace must not be blank" }

        requireNoNul(namespace, "Namespace")
        require(!namespace.contains('{') && !namespace.contains('}')) {
            "Namespace must not contain '{' or '}'"
        }
        require(negativeTtl == null || negativeTtl.isPositive()) { "Negative TTL must be positive" }
    }

    private val slotTag = "{$namespace}"
    private val keyPrefix = "$namespace:$slotTag"

    private val streamKey = "$keyPrefix$STREAM_SUFFIX"
    private val versionKey = "$keyPrefix$VERSION_KEY_SUFFIX"
    private val idsKey = "$keyPrefix$IDS_KEY_SUFFIX"

    private val instanceId = RedisComponentProvider.instance.createOriginId()

    private val scriptExecutor = LuaScriptExecutor.getInstance(api, LuaScripts)
    private val stream: RStream<String, String> by lazy {
        api.rawRedisson.getStream(streamKey, StringCodec)
    }
    private val wakeupBus = SyncStreamWakeupBus.getInstance(api)
    private val wakeups = Channel<Unit>(Channel.CONFLATED)

    private val nearCache = NearCache(
        Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfter(CacheEntryExpiry<V>(ttl = ttl, negativeTtl = negativeTtl))
            .build(),
    )
    private val refreshGate = Caffeine.newBuilder()
        .expireAfterWrite(5.seconds)
        .maximumSize(100_000)
        .build<String, Unit>()

    private val lastVersion = AtomicLong(0L)
    private val cursorId = AtomicReference(StreamMessageId(0, 0))

    // Pre-computed per-instance constants reused on every Lua script invocation.
    // These avoid reallocating identical Strings / List<Any> wrappers on the hot path.
    private val messageDelimiterStr: String = MESSAGE_DELIMITER.toString()
    private val maxStreamLengthStr: String = MAX_STREAM_LENGTH.toString()
    private val ttlMillisStr: String = ttl.inWholeMilliseconds.toString()
    private val negativeTtlMillisStr: String? = negativeTtl?.inWholeMilliseconds
        ?.coerceAtLeast(1)
        ?.toString()
    private val scriptKeys: List<Any> = listOf(idsKey, streamKey, versionKey)
    private val touchScriptKeys: List<Any> = listOf(idsKey)

    private fun localKey(key: K): String = keyToString(key)
    private fun redisKeyOf(localKey: String): String = "$keyPrefix$VALUE_KEY_INFIX$localKey"

    override fun init(): Mono<Void> {
        if (isDisposed) return Mono.error(IllegalStateException("Cache '$namespace' is disposed"))

        wakeupBus.register(streamKey = streamKey, originId = instanceId, wakeups = wakeups)

        return monoOf {
            wakeupBus.subscribe()
            cursorId.set(stream.fetchLatestStreamId())
        }
            .doOnSuccess {
                trackJob(startPolling())
                trackJob(startRefreshingTtl())
            }
            .then()
    }

    override fun dispose0() {
        try {
            runBlocking { wakeupBus.unregister(streamKey, wakeups) }
        } finally {
            clearNearCacheOnly()
        }
    }

    private fun startPolling(): Job {
        return stream.pollContinuously(cursorId = cursorId, wakeups = wakeups) {
            onSuccess { batch ->
                for ((messageId, fields) in batch) {
                    val type = fields[STREAM_FIELD_TYPE] ?: continue
                    val msg = fields[STREAM_FIELD_MSG] ?: continue

                    try {
                        processStreamMessage(type, msg)
                        cursorId.set(messageId)
                    } catch (t: Throwable) {
                        log.atWarning()
                            .withCause(t)
                            .log("Error processing stream event in cache '$namespace' ($streamKey)")
                        handleStreamFault()
                    }
                }
            }

            onFailure { e ->
                log.atWarning()
                    .withCause(e)
                    .log("Error polling stream for cache '$namespace' ($streamKey)")
                handleStreamFault()
            }
        }
    }

    private fun startRefreshingTtl(): Job {
        return RedisExpirableUtils.refreshContinuously(
            ttl,
            stream,
            api.rawRedisson.getAtomicLong(versionKey),
        )
    }

    private fun handleStreamFault() {
        lastVersion.set(0)
        clearNearCacheOnly()
    }

    private fun processStreamMessage(type: String, msg: String) {
        // version<NUL>origin<NUL>payload — parse without allocating an ArrayList per message.
        val firstDelim = msg.indexOf(MESSAGE_DELIMITER)

        if (firstDelim < 0) {
            log.atWarning()
                .log("Malformed stream message in cache '$namespace': $msg")

            return
        }

        val secondDelim = msg.indexOf(MESSAGE_DELIMITER, firstDelim + 1)
        val versionStr = msg.substring(0, firstDelim)
        val originId: String
        val payload: String

        if (secondDelim < 0) { // payload omitted in message
            originId = msg.substring(firstDelim + 1)
            payload = ""
        } else {
            originId = msg.substring(firstDelim + 1, secondDelim)
            payload = msg.substring(secondDelim + 1)
        }

        val version = versionStr.toLongOrNull()

        if (version == null) {
            log.atWarning()
                .log("Invalid version '$versionStr' in stream message for cache '$namespace'")

            return
        }

        val oldVersion = lastVersion.getAndUpdate { currentVer ->
            when {
                currentVer == 0L -> version
                version <= currentVer -> currentVer
                else -> version
            }
        }

        val shouldInvalidate = oldVersion != 0L && version > oldVersion + 1

        if (shouldInvalidate) {
            log.atWarning()
                .log(
                    "Version gap detected in cache '$namespace': last=$oldVersion, new=$version. Clearing near-cache.",
                )
            clearNearCacheOnly()

            return
        }

        if (originId == instanceId) return

        when (type) {
            OP_ALL -> {
                clearNearCacheOnly()
            }

            OP_VAL -> {
                if (payload.isNotEmpty()) {
                    discardNearEntry(payload)
                }
            }

            else -> {
                log.atWarning()
                    .log("Unknown event type '$type' in stream for cache '$namespace'")
            }
        }
    }

    override suspend fun getCached(key: K): V? {
        val entry = lookup(localKey(key))

        return (entry as? CacheEntry.Value)?.value
    }

    /**
     * Reads the near cache, then Redis.
     *
     * A value refreshes its TTL; a remembered `null` does not, so it ends [negativeTtl] after it
     * was written. A value that cannot be decoded does not either.
     *
     * @return the entry, or `null` if neither holds a readable one
     */
    private suspend fun lookup(localKey: String): CacheEntry<V>? {
        when (val entry = nearCache.getIfPresent(localKey)) {
            is CacheEntry.Value -> {
                refreshTtl(localKey)

                return entry
            }

            CacheEntry.Null -> return entry
            null -> Unit
        }

        val redisKey = redisKeyOf(localKey)
        val bucket = api.rawRedisson.getBucket<String>(redisKey, StringCodec)
        val stamp = nearCache.stamp(localKey)
        val raw = bucket.getAsync().awaitReply() ?: return null

        if (raw == NULL_MARKER) {
            nearCache.putUnlessInvalidated(localKey, CacheEntry.Null, stamp)

            return CacheEntry.Null
        }

        val value = api.json.decodeCachedValue(serializer, raw, redisKey) ?: return null

        if (!refreshTtl(localKey)) {
            bucket.expireAsync(ttl.toJavaDuration()).awaitReply()
        }

        val entry = CacheEntry.Value(value)
        nearCache.putUnlessInvalidated(localKey, entry, stamp)

        return entry
    }

    override suspend fun put(key: K, value: V) {
        val localKey = localKey(key)
        requireNoNul(localKey, "key")
        val raw = api.json.encodeToString(serializer, value)
        val stamp = nearCache.stamp(localKey)

        writeAndApply(
            write = {
                scriptExecutor.execute<Long>(
                    PUT_SCRIPT,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.LONG,
                    scriptKeys,
                    instanceId,
                    messageDelimiterStr,
                    maxStreamLengthStr,
                    ttlMillisStr,
                    STREAM_FIELD_TYPE,
                    STREAM_FIELD_MSG,
                    OP_VAL,
                    localKey,
                    raw,
                    keyPrefix,
                )
            },
            apply = { nearCache.putUnlessInvalidated(localKey, CacheEntry.Value(value), stamp) },
            discard = { discardNearEntry(localKey) },
        )
    }

    override suspend fun cachedOrLoad(key: K, loader: suspend () -> V): V {
        getCached(key)?.let { return it }
        val loaded = loader()
        put(key, loaded)

        return loaded
    }

    override suspend fun cachedOrLoadNullable(key: K, loader: suspend () -> V?): V? {
        when (val entry = lookup(localKey(key))) {
            is CacheEntry.Value -> return entry.value
            CacheEntry.Null -> return null
            null -> Unit
        }

        val loaded = loader()

        if (loaded != null) {
            put(key, loaded)
        } else {
            putNull(key)
        }

        return loaded
    }

    private suspend fun putNull(key: K) {
        val negativeTtlMillis = negativeTtlMillisStr ?: return
        val localKey = localKey(key)
        requireNoNul(localKey, "key")
        val stamp = nearCache.stamp(localKey)

        writeAndApply(
            write = {
                scriptExecutor.execute<Long>(
                    PUT_NULL_SCRIPT,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.LONG,
                    scriptKeys,
                    instanceId,
                    messageDelimiterStr,
                    maxStreamLengthStr,
                    ttlMillisStr,
                    STREAM_FIELD_TYPE,
                    STREAM_FIELD_MSG,
                    OP_VAL,
                    localKey,
                    keyPrefix,
                    negativeTtlMillis,
                )
            },
            apply = { nearCache.putUnlessInvalidated(localKey, CacheEntry.Null, stamp) },
            discard = { discardNearEntry(localKey) },
        )
    }

    override suspend fun invalidate(key: K): Long {
        val localKey = localKey(key)
        requireNoNul(localKey, "key")

        return writeAndApply(
            write = {
                scriptExecutor.execute<Long>(
                    REMOVE_SCRIPT,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.LONG,
                    scriptKeys,
                    instanceId,
                    messageDelimiterStr,
                    maxStreamLengthStr,
                    ttlMillisStr,
                    STREAM_FIELD_TYPE,
                    STREAM_FIELD_MSG,
                    OP_VAL,
                    localKey,
                    keyPrefix,
                )
            },
            apply = { removed ->
                if (removed > 0) {
                    discardNearEntry(localKey)
                }
            },
            discard = { discardNearEntry(localKey) },
        )
    }

    override suspend fun invalidateAll(): Long {
        return writeAndApply(
            write = {
                scriptExecutor.execute<Long>(
                    CLEAR_SCRIPT,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.LONG,
                    scriptKeys,
                    instanceId,
                    messageDelimiterStr,
                    maxStreamLengthStr,
                    ttlMillisStr,
                    STREAM_FIELD_TYPE,
                    STREAM_FIELD_MSG,
                    OP_ALL,
                    keyPrefix,
                )
            },
            apply = { clearNearCacheOnly() },
            discard = ::clearNearCacheOnly,
        )
    }

    /**
     * @return `true` if the TTL refresh script was dispatched, `false` if the refresh gate
     *         suppressed it
     */
    private fun refreshTtl(localKey: String): Boolean {
        val shouldRefresh = refreshGate.asMap().putIfAbsent(localKey, Unit) == null
        if (!shouldRefresh) return false

        launchLogged(
            failureMessage = {
                "Failed to refresh TTL for key ${redisKeyOf(localKey)} in cache '$namespace'"
            },
            command = {
                scriptExecutor.execute<Long>(
                    TOUCH_SCRIPT,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.LONG,
                    keys = touchScriptKeys,
                    ttlMillisStr,
                    localKey,
                    keyPrefix,
                )
            },
        )

        return true
    }

    private fun discardNearEntry(localKey: String) {
        nearCache.invalidate(localKey)
        refreshGate.invalidate(localKey)
    }

    private fun clearNearCacheOnly() {
        nearCache.invalidateAll()
        refreshGate.invalidateAll()
    }
}
