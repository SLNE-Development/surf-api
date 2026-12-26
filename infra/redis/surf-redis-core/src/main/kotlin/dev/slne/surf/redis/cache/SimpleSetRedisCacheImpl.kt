package dev.slne.surf.redis.cache

import com.github.benmanes.caffeine.cache.Caffeine
import com.sksamuel.aedile.core.expireAfterWrite
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.RedisComponentProvider
import dev.slne.surf.redis.cache.SimpleSetRedisCacheImpl.Companion.ID_FAN_OUT_CHUNK
import dev.slne.surf.redis.sync.SyncStreamWakeupBus
import dev.slne.surf.redis.util.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.KSerializer
import org.redisson.api.RScript
import org.redisson.api.RStream
import org.redisson.api.stream.StreamMessageId
import org.redisson.client.codec.StringCodec
import reactor.core.publisher.Mono
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.toJavaDuration

class SimpleSetRedisCacheImpl<T : Any>(
    private val namespace: String,
    private val serializer: KSerializer<T>,
    private val idOf: (T) -> String,
    private val indexes: RedisSetIndexes<T> = RedisSetIndexes.empty(),
    private val ttl: Duration,
    private val negativeTtl: Duration?,
    private val api: RedisApi,
    nearValueCacheSize: Long = 10_000,
    nearIndexCacheSize: Long = 50_000,
) : DisposableAware(), SimpleSetRedisCache<T>, ManagedRedisComponent {
    private companion object {
        private val log = logger()

        const val STREAM_FIELD_TYPE = "T"
        const val STREAM_FIELD_MSG = "M"

        private const val STREAM_SUFFIX = ":__stream__"
        private const val VERSION_KEY_SUFFIX = ":__version__"
        private const val IDS_KEY_SUFFIX = ":__ids__"
        private const val VALUE_KEY_INFIX = ":__val__:"
        private const val INDEX_KEY_INFIX = ":__idx__:"
        private const val NULL_MARKER = "__NULL__"
        private const val LOCAL_IDS_CACHE_KEY = "__ids__"
        private const val MAX_CONCURRENT_REDIS_OPS = 64
        private const val ID_FAN_OUT_CHUNK = 1000
        private const val MESSAGE_DELIMITER = '\u0000'
        private const val STREAM_MAX_LENGTH = 10_000

        private const val OP_ALL = "A"
        private const val OP_VAL = "V"
        private const val OP_IDS = "IS"
        private const val OP_IDX = "IX"

        private const val UPSERT_SCRIPT = "upsert"
        private const val REMOVE_ID_SCRIPT = "remove_by_id"
        private const val REMOVE_INDEX_SCRIPT = "remove_by_index"
        private const val CLEAR_SCRIPT = "clear"
        private const val TOUCH_SCRIPT = "touch_value"
        private const val HEAL_INDEX_SCRIPT = "heal_index"

        private object LuaScripts : LuaScriptRegistry("lua/cache/simple-indexed") {
            init {
                load(UPSERT_SCRIPT)
                load(REMOVE_ID_SCRIPT)
                load(REMOVE_INDEX_SCRIPT)
                load(CLEAR_SCRIPT)
                load(TOUCH_SCRIPT)
                load(HEAL_INDEX_SCRIPT)
            }
        }

        private fun requireNoNul(s: String, label: String) {
            require(!s.contains(MESSAGE_DELIMITER)) { "$label must not contain NUL char" }
        }
    }

    init {
        require(namespace.isNotBlank()) { "namespace must not be blank" }

        requireNoNul(namespace, "namespace")
        require(!namespace.contains('{') && !namespace.contains('}')) {
            "namespace must not contain '{' or '}' (used for Redis Cluster hash tags)"
        }
        require(negativeTtl == null || negativeTtl.isPositive()) { "negative TTL must be positive" }
    }

    private val slotTag = "{$namespace}"
    private val keyPrefix = "$namespace:$slotTag"

    private val idsRedisKey = "$keyPrefix$IDS_KEY_SUFFIX"
    private fun valueRedisKey(id: String) = "$keyPrefix$VALUE_KEY_INFIX$id"
    private fun indexRedisKey(indexName: String, indexValue: String): String {
        return "$keyPrefix$INDEX_KEY_INFIX$indexName:$indexValue"
    }

    private val streamKey = "$keyPrefix$STREAM_SUFFIX"
    private val versionKey = "$keyPrefix$VERSION_KEY_SUFFIX"

    private val scriptExecutor = LuaScriptExecutor.getInstance(api, LuaScripts)
    private val stream: RStream<String, String> by lazy {
        api.rawRedisson.getStream(streamKey, StringCodec.INSTANCE)
    }
    private val wakeupBus = SyncStreamWakeupBus.getInstance(api)
    private val wakeups = Channel<Unit>(Channel.CONFLATED)

    private val nearValues = buildNearCache<T>(nearValueCacheSize)
    private val nearIds = buildNearCache<Set<String>>(1)
    private val nearIndexIds = buildNearCache<Set<String>>(nearIndexCacheSize)

    private val nearIndexAbsent = Caffeine.newBuilder()
        .maximumSize(nearIndexCacheSize)
        .expireAfterWrite(negativeTtl ?: Duration.ZERO)
        .build<String, Unit>()

    /**
     * Counts the invalidations of [nearIndexAbsent]. A lookup that ran its loader across an
     * invalidation does not remember its `null` result, because the element may have been stored
     * while the loader was running.
     */
    private val absenceInvalidations = AtomicLong(0L)

    private val refreshGate = Caffeine.newBuilder()
        .expireAfterWrite((ttl / 4).coerceIn(250.milliseconds, 1.hours))
        .maximumSize(100_000)
        .build<String, Unit>()

    private val lastVersion = AtomicLong(0L)
    private val cursorId = AtomicReference(StreamMessageId(0, 0))

    private val instanceId = RedisComponentProvider.instance.createOriginId()

    // Pre-computed per-instance constants reused on every Lua script invocation. These avoid
    // reallocating identical Strings / List<Any> wrappers on the hot path.
    private val messageDelimiterStr: String = MESSAGE_DELIMITER.toString()
    private val streamMaxLengthStr: String = STREAM_MAX_LENGTH.toString()
    private val ttlMillisStr: String = ttl.inWholeMilliseconds.toString()
    private val scriptKeys: List<Any> = listOf(idsRedisKey, streamKey, versionKey)
    private val touchScriptKeys: List<Any> = listOf(idsRedisKey)
    private val indicesSizeStr: String = indexes.all.size.toString()
    private val indexNames: Array<String> = indexes.all
        .map { index ->
            index.name.also { requireNoNul(it, "indexName") }
        }.toTypedArray()

    private fun <V : Any> buildNearCache(maxSize: Long): NearCache<V> {
        val entries = Caffeine.newBuilder()
            .maximumSize(maxSize)
            .expireAfter(CacheEntryExpiry<V>(ttl = ttl, negativeTtl = negativeTtl))
            .build<String, CacheEntry<V>>()

        return NearCache(entries)
    }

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
        // Parse "version<NUL>origin<NUL>payload" without allocating an ArrayList per message.

        val firstDelim = msg.indexOf(MESSAGE_DELIMITER)

        if (firstDelim < 0) {
            log.atWarning()
                .log("Malformed stream message on '$streamKey': $msg")

            return
        }

        val secondDelim = msg.indexOf(MESSAGE_DELIMITER, firstDelim + 1)
        val versionStr = msg.substring(0, firstDelim)
        val originId: String
        val payload: String

        if (secondDelim < 0) { // no payload
            originId = msg.substring(firstDelim + 1)
            payload = ""
        } else {
            originId = msg.substring(firstDelim + 1, secondDelim)
            payload = msg.substring(secondDelim + 1)
        }

        val version = versionStr.toLongOrNull()

        if (version == null) {
            log.atWarning()
                .log("Invalid version '$versionStr' in stream message on '$streamKey'")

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
                    nearValues.invalidate(payload)
                    refreshGate.invalidate("$OP_VAL$MESSAGE_DELIMITER$payload")
                }
            }

            OP_IDS -> {
                nearIds.invalidate(LOCAL_IDS_CACHE_KEY)
                refreshGate.invalidate(OP_IDS)
            }

            OP_IDX -> {
                // Payload is "<indexName><NUL><indexValue>"
                val sepIdx = payload.indexOf(MESSAGE_DELIMITER)

                if (sepIdx >= 0) {
                    val idxName = payload.substring(0, sepIdx)
                    val idxValue = payload.substring(sepIdx + 1)
                    val cacheKey = indexCacheKey(idxName, idxValue)
                    nearIndexIds.invalidate(cacheKey)
                    invalidateAbsence(cacheKey)
                    refreshGate.invalidate(
                        "$OP_IDX$MESSAGE_DELIMITER$idxName$MESSAGE_DELIMITER$idxValue",
                    )
                }
            }

            else -> {
                log.atWarning()
                    .log("Unknown cache invalidation type '$type' for cache '$namespace'")
            }
        }
    }

    /**
     * Runs [action] for every id, at most [ID_FAN_OUT_CHUNK] coroutines in flight at a time.
     */
    private suspend inline fun forEachIdChunked(
        ids: Set<String>,
        crossinline action: suspend (String) -> Unit,
    ) {
        val iterator = ids.iterator()

        while (iterator.hasNext()) {
            coroutineScope {
                var remaining = ID_FAN_OUT_CHUNK

                while (remaining-- > 0 && iterator.hasNext()) {
                    val id = iterator.next()
                    launch { action(id) }
                }
            }
        }
    }

    private fun indexCacheKey(indexName: String, indexValue: String): String {
        return "$indexName$MESSAGE_DELIMITER$indexValue"
    }

    private fun refreshKeyVal(id: String): String = "$OP_VAL$MESSAGE_DELIMITER$id"
    private fun refreshKeyIds(): String = OP_IDS
    private fun refreshKeyIdx(indexName: String, indexValue: String): String {
        return "$OP_IDX$MESSAGE_DELIMITER$indexName$MESSAGE_DELIMITER$indexValue"
    }

    /**
     * @return `true` if the TTL refresh script was dispatched, `false` if the refresh gate
     *         suppressed it
     */
    private fun refreshValueTtl(id: String): Boolean {
        return refreshTtl(refreshKeyVal(id)) {
            val argv = arrayOfNulls<Any>(4 + indexNames.size)
            argv[0] = ttlMillisStr
            argv[1] = keyPrefix
            argv[2] = id
            argv[3] = indicesSizeStr

            for (i in indexNames.indices) {
                argv[4 + i] = indexNames[i]
            }

            launchLogged(
                failureMessage = { "Failed to refresh TTL via TOUCH_VALUE for id=$id" },
                command = {
                    @Suppress("UNCHECKED_CAST")
                    scriptExecutor.execute<Long>(
                        TOUCH_SCRIPT,
                        RScript.Mode.READ_WRITE,
                        RScript.ReturnType.LONG,
                        keys = touchScriptKeys,
                        *(argv as Array<Any>),
                    )
                },
            )
        }
    }

    private fun refreshIdsTtl() {
        refreshTtl(refreshKeyIds()) { expireLogged(idsRedisKey) }
    }

    private fun refreshIndexTtl(indexName: String, indexValue: String) {
        val key = indexRedisKey(indexName, indexValue)
        refreshTtl(refreshKeyIdx(indexName, indexValue)) { expireLogged(key) }
    }

    private fun expireLogged(setKey: String) {
        launchLogged(
            failureMessage = { "Failed to refresh TTL for $setKey" },
            command = {
                api.rawRedisson.getSet<String>(setKey, StringCodec.INSTANCE)
                    .expireAsync(ttl.toJavaDuration())
                    .await()
            },
        )
    }

    /**
     * Runs [action] unless the refresh gate already holds [gateKey].
     *
     * @return `true` if [action] ran, `false` if the refresh gate suppressed it
     */
    private fun refreshTtl(gateKey: String, action: () -> Unit): Boolean {
        val inserted = refreshGate.asMap().putIfAbsent(gateKey, Unit) == null
        if (!inserted) return false

        action()

        return true
    }

    override suspend fun getCachedById(id: String): T? {
        val entry = lookup(id)

        return (entry as? CacheEntry.Value)?.value
    }

    /**
     * Reads the near cache, then Redis, and refreshes the TTL of the element it finds.
     *
     * @return the element, [CacheEntry.Null] when there is none, or `null` when the stored value
     * cannot be decoded, which leaves its TTL unchanged
     */
    private suspend fun lookup(id: String): CacheEntry<T>? {
        val normId = id.trim()
        if (normId.isEmpty()) return CacheEntry.Null

        requireNoNul(normId, "id")

        when (val entry = nearValues.getIfPresent(normId)) {
            is CacheEntry.Value -> {
                refreshValueTtl(normId)

                return entry
            }

            CacheEntry.Null -> {
                refreshValueTtl(normId)

                return entry
            }

            null -> Unit
        }

        val redisKey = valueRedisKey(normId)
        val bucket = api.rawRedisson.getBucket<String>(redisKey, StringCodec.INSTANCE)
        val stamp = nearValues.stamp(normId)
        val raw = bucket.getAsync().awaitReply() ?: run {
            nearValues.putUnlessInvalidated(normId, CacheEntry.Null, stamp)

            return CacheEntry.Null
        }

        val entry = if (raw == NULL_MARKER) {
            CacheEntry.Null
        } else {
            val value = api.json.decodeCachedValue(serializer, raw, redisKey) ?: return null
            CacheEntry.Value(value)
        }

        if (!refreshValueTtl(normId)) {
            bucket.expireAsync(ttl.toJavaDuration()).awaitReply()
        }

        nearValues.putUnlessInvalidated(normId, entry, stamp)

        return entry
    }

    /**
     * Checks that [index] belongs to this cache and returns the string form of [value].
     */
    private fun <V : Any> queryValueOf(index: RedisSetIndex<T, V>, value: V): String {
        require(indexes.containsSameInstance(index)) {
            "Index '${index.name}' is not registered in this cache instance. " +
                "Use the index object from the same RedisSetIndexes registry that you passed " +
                "into the cache."
        }

        val queryValue = index.valueString(value)
        requireNoNul(index.name, "indexName")
        requireNoNul(queryValue, "indexValue")

        return queryValue
    }

    override suspend fun <V : Any> findByIndexCached(index: RedisSetIndex<T, V>, value: V): Set<T> {
        val queryValue = queryValueOf(index, value)
        val cacheKey = indexCacheKey(index.name, queryValue)
        val stamp = nearIndexIds.stamp(cacheKey)

        val loadedIds: Set<String> = when (val entry = nearIndexIds.getIfPresent(cacheKey)) {
            is CacheEntry.Value -> {
                refreshIndexTtl(index.name, queryValue)
                entry.value
            }

            CacheEntry.Null -> emptySet()
            else -> {
                val redisKey = indexRedisKey(index.name, queryValue)
                val set = api.rawRedisson.getSet<String>(redisKey, StringCodec.INSTANCE)
                val ids = set.readAllAsync().awaitReply().orEmpty()
                set.expireAsync(ttl.toJavaDuration()).awaitReply()

                nearIndexIds.putUnlessInvalidated(
                    cacheKey,
                    if (ids.isEmpty()) CacheEntry.Null else CacheEntry.Value(ids),
                    stamp,
                )
                ids
            }
        }

        if (loadedIds.isEmpty()) return emptySet()

        val result = ConcurrentHashMap.newKeySet<T>(loadedIds.size)
        val filteredIds = ConcurrentHashMap.newKeySet<String>(loadedIds.size)
        val changed = AtomicBoolean(false)
        val hasStaleNearEntry = AtomicBoolean(false)
        val semaphore = Semaphore(MAX_CONCURRENT_REDIS_OPS)

        forEachIdChunked(loadedIds) { id ->
            semaphore.withPermit {
                val element = getCachedById(id)
                val isIndexed = element != null &&
                    index.extractStringsSequence(element).any { it == queryValue }

                if (isIndexed) {
                    filteredIds.add(id)
                    result.add(element)
                } else if (removeStaleIndexEntry(index.name, queryValue, id)) {
                    changed.set(true)
                } else {
                    nearValues.invalidate(id)
                    hasStaleNearEntry.set(true)
                }
            }
        }

        if (hasStaleNearEntry.get()) {
            nearIndexIds.invalidate(cacheKey)
        } else if (changed.get()) {
            nearIndexIds.putUnlessInvalidated(
                cacheKey,
                if (filteredIds.isEmpty()) CacheEntry.Null else CacheEntry.Value(filteredIds),
                stamp,
            )
        }

        return result
    }

    /**
     * Removes [id] from the shared Redis set of the index value unless Redis still holds the
     * element with that index value. The check and the removal run as one Lua script, because the
     * caller's near cache can lag behind an upsert on another node.
     *
     * @return `true` if the id was removed, `false` if Redis still holds the element
     */
    private suspend fun removeStaleIndexEntry(
        indexName: String,
        indexValue: String,
        id: String,
    ): Boolean {
        val removed = scriptExecutor.execute<Long>(
            HEAL_INDEX_SCRIPT,
            RScript.Mode.READ_WRITE,
            RScript.ReturnType.LONG,
            listOf(indexRedisKey(indexName, indexValue)),
            keyPrefix,
            id,
            indexName,
            indexValue,
        )

        return removed == 1L
    }

    override suspend fun put(element: T): Boolean {
        val ttlMillis = ttl.inWholeMilliseconds
        require(ttlMillis > 0) { "ttl must be > 0ms" }

        val id = idOf(element).trim()
        require(id.isNotEmpty()) { "idOf(element) returned blank id" }

        requireNoNul(id, "id")

        val raw = api.json.encodeToString(serializer, element)

        val indices = indexes.all

        // Pre-extract all values so we know the total argv size upfront and can build the
        // Array<Any> directly without intermediate ArrayList allocations.
        var totalValues = 0
        val perIndexValues: Array<Set<String>> = Array(indices.size) { i ->
            val idx = indices[i]
            requireNoNul(idx.name, "indexName")
            val values = idx.extractStrings(element)
            for (v in values) requireNoNul(v, "indexValue")
            totalValues += values.size
            values
        }

        // Layout: instanceId, delim, maxLen, ttl, fieldType, fieldMsg, keyPrefix, id, raw,
        // indexCount, then for each index: name, valueCount, value1..valueN
        val argvSize = 10 + indices.size * 2 + totalValues
        val argv = arrayOfNulls<Any>(argvSize)
        argv[0] = instanceId
        argv[1] = messageDelimiterStr
        argv[2] = streamMaxLengthStr
        argv[3] = ttlMillisStr
        argv[4] = STREAM_FIELD_TYPE
        argv[5] = STREAM_FIELD_MSG
        argv[6] = keyPrefix
        argv[7] = id
        argv[8] = raw
        argv[9] = indicesSizeStr
        var pos = 10

        for (i in indices.indices) {
            argv[pos++] = indexNames[i]
            val values = perIndexValues[i]
            argv[pos++] = values.size.toString()

            for (v in values) {
                argv[pos++] = v
            }
        }

        val stamp = nearValues.stamp(id)
        val (wasNew) = writeAndApply(
            write = {
                @Suppress("UNCHECKED_CAST")
                val reply = scriptExecutor.execute<List<Any>>(
                    UPSERT_SCRIPT,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.LIST,
                    scriptKeys,
                    *(argv as Array<Any>),
                )

                parseLuaFlagAndTouched(reply)
            },
            apply = { (wasNew, touchedIndices) ->
                nearValues.putUnlessInvalidated(id, CacheEntry.Value(element), stamp)

                if (wasNew) {
                    nearIds.invalidate(LOCAL_IDS_CACHE_KEY)
                }

                for ((idxName, idxValue) in touchedIndices) {
                    val cacheKey = indexCacheKey(idxName, idxValue)
                    nearIndexIds.invalidate(cacheKey)
                    invalidateAbsence(cacheKey)
                }
            },
            discard = ::clearNearCacheOnly,
        )

        return wasNew
    }

    override suspend fun findCached(condition: (T) -> Boolean): Set<T> {
        val ids = getAllIdsCached()
        if (ids.isEmpty()) return emptySet()

        val idsRedis = api.rawRedisson.getSet<String>(idsRedisKey, StringCodec.INSTANCE)
        val result = ConcurrentHashMap.newKeySet<T>()
        val semaphore = Semaphore(MAX_CONCURRENT_REDIS_OPS)

        forEachIdChunked(ids) { id ->
            semaphore.withPermit {
                when (val entry = lookup(id)) {
                    is CacheEntry.Value -> if (condition(entry.value)) {
                        result.add(entry.value)
                    }

                    CacheEntry.Null -> {
                        idsRedis.removeAsync(id).awaitReply()
                        nearIds.invalidate(LOCAL_IDS_CACHE_KEY)
                    }

                    null -> Unit
                }
            }
        }

        return result
    }

    override suspend fun findCachedOrLoad(condition: (T) -> Boolean, loader: suspend () -> T): T {
        findCached(condition).firstOrNull()?.let { return it }
        val loaded = loader()
        put(loaded)

        return loaded
    }

    override suspend fun <V : Any> findCachedByIndexOrLoad(
        index: RedisSetIndex<T, V>,
        value: V,
        loader: suspend () -> T,
    ): T {
        val cached = findFirstByIndexCached(index, value)
        if (cached != null) return cached

        val loaded = loader()
        put(loaded)

        return loaded
    }

    override suspend fun findCachedOrLoadNullable(
        condition: (T) -> Boolean,
        loader: suspend () -> T?,
    ): T? {
        findCached(condition).firstOrNull()?.let { return it }
        val loaded = loader() ?: return null

        put(loaded)

        return loaded
    }

    override suspend fun <V : Any> findCachedByIndexOrLoadNullable(
        index: RedisSetIndex<T, V>,
        value: V,
        loader: suspend () -> T?,
    ): T? {
        val absentKey = indexCacheKey(index.name, queryValueOf(index, value))
        if (nearIndexAbsent.getIfPresent(absentKey) != null) return null

        val cached = findFirstByIndexCached(index, value)
        if (cached != null) return cached

        val invalidationsBefore = absenceInvalidations.get()
        val loaded = loader()

        if (loaded == null) {
            if (absenceInvalidations.get() == invalidationsBefore) {
                nearIndexAbsent.put(absentKey, Unit)
            }

            return null
        }

        put(loaded)

        return loaded
    }

    override suspend fun removeIf(predicate: (T) -> Boolean): Boolean {
        val ids = getAllIdsCached()
        if (ids.isEmpty()) return false

        val removedAny = AtomicBoolean(false)
        val semaphore = Semaphore(MAX_CONCURRENT_REDIS_OPS)

        forEachIdChunked(ids) { id ->
            semaphore.withPermit {
                val value = getCachedById(id)

                if (value != null && predicate(value)) {
                    removedAny.set(true)
                    removeById(id)
                }
            }
        }

        return removedAny.get()
    }

    override suspend fun removeById(id: String): Boolean {
        val normId = id.trim()
        if (normId.isEmpty()) return false

        requireNoNul(normId, "id")

        val indices = indexes.all
        val argv = arrayOfNulls<Any>(9 + indices.size)
        argv[0] = instanceId
        argv[1] = messageDelimiterStr
        argv[2] = streamMaxLengthStr
        argv[3] = ttlMillisStr
        argv[4] = STREAM_FIELD_TYPE
        argv[5] = STREAM_FIELD_MSG
        argv[6] = keyPrefix
        argv[7] = normId
        argv[8] = indicesSizeStr

        for (i in indexNames.indices) {
            argv[9 + i] = indexNames[i]
        }

        val (wasRemoved) = writeAndApply(
            write = {
                @Suppress("UNCHECKED_CAST")
                val reply = scriptExecutor.execute<List<Any>>(
                    REMOVE_ID_SCRIPT,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.LIST,
                    scriptKeys,
                    *(argv as Array<Any>),
                )

                parseLuaFlagAndTouched(reply)
            },
            apply = { (removed, touched) ->
                if (removed) {
                    nearValues.invalidate(normId)
                    nearIds.invalidate(LOCAL_IDS_CACHE_KEY)
                    refreshGate.invalidate(refreshKeyVal(normId))

                    for ((idxName, idxValue) in touched) {
                        nearIndexIds.invalidate(indexCacheKey(idxName, idxValue))
                    }
                }
            },
            discard = ::clearNearCacheOnly,
        )

        return wasRemoved
    }

    override suspend fun <V : Any> removeByIndex(index: RedisSetIndex<T, V>, value: V): Boolean {
        val queryValue = queryValueOf(index, value)
        val indices = indexes.all
        val argv = arrayOfNulls<Any>(10 + indices.size)
        argv[0] = instanceId
        argv[1] = messageDelimiterStr
        argv[2] = streamMaxLengthStr
        argv[3] = ttlMillisStr
        argv[4] = STREAM_FIELD_TYPE
        argv[5] = STREAM_FIELD_MSG
        argv[6] = keyPrefix
        argv[7] = index.name
        argv[8] = queryValue
        argv[9] = indicesSizeStr

        for (i in indexNames.indices) {
            argv[10 + i] = indexNames[i]
        }

        val removedCount = writeAndApply(
            write = {
                @Suppress("UNCHECKED_CAST")
                scriptExecutor.execute<Long>(
                    REMOVE_INDEX_SCRIPT,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.LONG,
                    scriptKeys,
                    *(argv as Array<Any>),
                )
            },
            apply = { removed ->
                if (removed > 0L) {
                    clearNearCacheOnly()
                }
            },
            discard = ::clearNearCacheOnly,
        )

        return removedCount > 0L
    }

    override suspend fun invalidateAll(): Long {
        val indices = indexes.all
        val argv = arrayOfNulls<Any>(8 + indices.size)
        argv[0] = instanceId
        argv[1] = messageDelimiterStr
        argv[2] = streamMaxLengthStr
        argv[3] = ttlMillisStr
        argv[4] = STREAM_FIELD_TYPE
        argv[5] = STREAM_FIELD_MSG
        argv[6] = keyPrefix
        argv[7] = indicesSizeStr

        for (i in indexNames.indices) {
            argv[8 + i] = indexNames[i]
        }

        return writeAndApply(
            write = {
                @Suppress("UNCHECKED_CAST")
                scriptExecutor.execute<Long>(
                    CLEAR_SCRIPT,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.LONG,
                    scriptKeys,
                    *(argv as Array<Any>),
                )
            },
            apply = { clearNearCacheOnly() },
            discard = ::clearNearCacheOnly,
        )
    }

    private suspend fun getAllIdsCached(): Set<String> {
        when (val entry = nearIds.getIfPresent(LOCAL_IDS_CACHE_KEY)) {
            is CacheEntry.Value -> {
                refreshIdsTtl()

                return entry.value
            }

            CacheEntry.Null -> {
                return emptySet()
            }

            null -> {
                val set = api.rawRedisson.getSet<String>(idsRedisKey, StringCodec.INSTANCE)
                val stamp = nearIds.stamp(LOCAL_IDS_CACHE_KEY)
                val ids = set.readAllAsync().awaitReply().orEmpty()
                set.expireAsync(ttl.toJavaDuration()).awaitReply()
                nearIds.putUnlessInvalidated(
                    LOCAL_IDS_CACHE_KEY,
                    if (ids.isEmpty()) CacheEntry.Null else CacheEntry.Value(ids),
                    stamp,
                )

                return ids
            }
        }
    }

    override fun clearNearCacheOnly() {
        nearValues.invalidateAll()
        nearIds.invalidateAll()
        nearIndexIds.invalidateAll()
        absenceInvalidations.incrementAndGet()
        nearIndexAbsent.invalidateAll()
        refreshGate.invalidateAll()
    }

    private fun invalidateAbsence(cacheKey: String) {
        absenceInvalidations.incrementAndGet()
        nearIndexAbsent.invalidate(cacheKey)
    }

    private fun parseLuaFlagAndTouched(
        result: List<Any?>,
    ): Pair<Boolean, Set<Pair<String, String>>> {
        if (result.isEmpty()) return false to emptySet()

        val flag = when (val v = result[0]) {
            is Number -> v.toLong() == 1L
            else -> v?.toString()?.toLongOrNull() == 1L
        }

        val touched = LinkedHashSet<Pair<String, String>>()

        for (i in 1 until result.size) {
            val s = result[i]?.toString() ?: continue

            val parts = s.split(MESSAGE_DELIMITER, limit = 2)

            if (parts.size == 2) {
                touched.add(parts[0] to parts[1])
            }
        }

        return flag to touched
    }
}
