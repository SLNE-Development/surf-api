package dev.slne.surf.redis.sync.map

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.sync.AbstractStreamSyncStructure
import dev.slne.surf.redis.sync.AbstractSyncStructure
import dev.slne.surf.redis.sync.AbstractSyncStructure.SimpleVersionedSnapshot
import dev.slne.surf.redis.sync.SyncValueCodec
import dev.slne.surf.redis.util.LuaScriptRegistry
import dev.slne.surf.redis.util.RedisExpirableUtils
import dev.slne.surf.redis.util.awaitPresentReply
import dev.slne.surf.redis.util.awaitReply
import kotlinx.coroutines.reactor.awaitSingle
import org.redisson.api.DeletedObjectListener
import org.redisson.api.ExpiredObjectListener
import org.redisson.client.codec.StringCodec
import reactor.core.publisher.Mono
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.time.Duration

class SyncMapImpl<K : Any, V : Any> internal constructor(
    api: RedisApi,
    id: String,
    ttl: Duration,
    private val keyCodec: SyncValueCodec<K>,
    private val valueCodec: SyncValueCodec<V>,
) : AbstractStreamSyncStructure<SyncMapChange<K, V>, SimpleVersionedSnapshot<Map<String, String>>>(
    api,
    id,
    ttl,
    Registry,
    NAMESPACE,
    CodecDescriptor.of(keyCodec, valueCodec),
), SyncMap<K, V> {

    companion object {
        private val log = logger()
        private const val NAMESPACE = AbstractSyncStructure.NAMESPACE + "map:"

        private const val EVENT_PUT = "P"
        private const val EVENT_REMOVE = "R"
        private const val EVENT_CLEAR = "C"

        private const val PUT_SCRIPT = "put"
        private const val REMOVE_SCRIPT = "remove"
        private const val REMOVE_MANY_SCRIPT = "remove-many"
        private const val CLEAR_SCRIPT = "clear"
        private const val SNAPSHOT_SCRIPT = "snapshot"
        private const val REPLACE_IF_EQUALS_SCRIPT = "replace-if-equals"
        private const val REMOVE_IF_EQUALS_SCRIPT = "remove-if-equals"
        private const val PUT_REMOTE_SCRIPT = "put-remote"
        private const val PUT_IF_ABSENT_SCRIPT = "put-if-absent"
        private const val REMOVE_REMOTE_SCRIPT = "remove-remote"

        private object Registry : LuaScriptRegistry("lua/sync/map") {
            init {
                load(PUT_SCRIPT)
                load(REMOVE_SCRIPT)
                load(REMOVE_MANY_SCRIPT)
                load(CLEAR_SCRIPT)

                load(SNAPSHOT_SCRIPT)
                load(REPLACE_IF_EQUALS_SCRIPT)
                load(REMOVE_IF_EQUALS_SCRIPT)
                load(PUT_REMOTE_SCRIPT)
                load(PUT_IF_ABSENT_SCRIPT)
                load(REMOVE_REMOTE_SCRIPT)
            }
        }
    }

    private val map = HashMap<K, V>()
    private val remoteMap by lazy {
        api.rawRedissonReactive.getMap<String, String>(dataKey, StringCodec.INSTANCE)
    }
    private val asyncMap by lazy {
        api.rawRedisson.getMap<String, String>(dataKey, StringCodec.INSTANCE)
    }

    override fun init(): Mono<Void> {
        return super.init()
            .doOnSuccess {
                trackDisposable(RedisExpirableUtils.refreshContinuously(ttl, remoteMap))
            }
            .then()
    }

    override fun registerListeners0(): List<Mono<Int>> {
        return listOf(
            remoteMap.addListener(DeletedObjectListener { requestResync() }),
            remoteMap.addListener(ExpiredObjectListener { requestResync() }),
        )
    }

    override fun snapshot(): HashMap<K, V> = lock.read { HashMap(map) }
    override fun size(): Int = lock.read { map.size }
    override fun containsKey(key: K): Boolean = lock.read { map.containsKey(key) }
    override fun get(key: K): V? = lock.read { map[key] }
    override fun isEmpty(): Boolean = lock.read { map.isEmpty() }

    override fun put(key: K, value: V): V? {
        val encodedKey = encodeKey(key)
        val encodedValue = encodeValue(value)
        val write = beginLocalWrite()
        val putWrite: LocalWrite
        val previous = lock.write {
            putWrite = write.forPut(map[key], value, encodedValue)
            map.put(key, value)
        }

        notifyListeners(SyncMapChange.Put(key, value, previous))
        writeToRemote(putWrite, PUT_SCRIPT, EVENT_PUT, encodedKey, encodedValue)

        return previous
    }

    /**
     * Returns this write for a put of [value] over [held], with an unchanged view when [value]
     * equals [held] and [held] encodes to [encodedValue].
     *
     * Redis compares encodings, so it commits a put of an equal value that encodes differently.
     */
    private fun LocalWrite.forPut(held: V?, value: V, encodedValue: String): LocalWrite {
        val isUnchanged = held != null && held == value && encodeValue(held) == encodedValue

        return if (isUnchanged) withUnchangedView() else this
    }

    override fun remove(key: K): V? {
        val encodedKey = encodeKey(key)
        val write = beginLocalWrite()
        val old = lock.write { map.remove(key) } ?: return null

        notifyListeners(SyncMapChange.Removed(key, old))
        writeToRemote(write, REMOVE_SCRIPT, EVENT_REMOVE, encodedKey)

        return old
    }

    override fun removeIf(predicate: (K, V) -> Boolean): Boolean {
        val write = beginLocalWrite()
        val encodedKeys = resyncOnFailure { removeLocally(predicate) } ?: return false

        writeBatchToRemote(write, REMOVE_MANY_SCRIPT, EVENT_REMOVE, *encodedKeys)

        return true
    }

    /**
     * Removes every entry that matches [predicate] from the local view and notifies the listeners
     * of each removal.
     *
     * @return the encoded keys of the removed entries, or `null` when no entry matched
     */
    private fun removeLocally(predicate: (K, V) -> Boolean): Array<String>? {
        val removed = ArrayList<Pair<K, V>>()

        lock.write {
            val iterator = map.entries.iterator()

            while (iterator.hasNext()) {
                val entry = iterator.next()

                if (predicate(entry.key, entry.value)) {
                    removed.add(entry.key to entry.value)
                    iterator.remove()
                }
            }
        }

        if (removed.isEmpty()) return null

        val encodedKeys = Array(removed.size) { index -> encodeKey(removed[index].first) }

        for ((key, value) in removed) {
            notifyListeners(SyncMapChange.Removed(key, value))
        }

        return encodedKeys
    }

    override fun clear() {
        val write = beginLocalWrite()
        val had = lock.write {
            val h = map.isNotEmpty()
            map.clear()
            h
        }
        if (!had) return

        notifyListeners(SyncMapChange.Cleared)
        writeToRemote(write, CLEAR_SCRIPT, EVENT_CLEAR)
    }

    override fun loadFromRemote0(): Mono<SimpleVersionedSnapshot<Map<String, String>>> {
        return readAtomicSnapshot(SNAPSHOT_SCRIPT)
            .map { raw ->
                require(raw.isNotEmpty()) {
                    "Empty snapshot result for SyncMap '$id'"
                }

                val payloadSize = raw.size - 1

                require(payloadSize % 2 == 0) {
                    "Malformed map snapshot for '$id': expected key/value pairs"
                }

                val version = raw.last().toString().toLong()
                val values = HashMap<String, String>(payloadSize / 2)

                var index = 0

                while (index < payloadSize) {
                    values[raw[index].toString()] = raw[index + 1].toString()
                    index += 2
                }

                SimpleVersionedSnapshot(values, version)
            }
    }

    override suspend fun getRemote(key: K): V? {
        return asyncMap.getAsync(encodeKey(key)).awaitReply()?.let(::decodeValue)
    }

    override suspend fun putAndAwait(key: K, value: V): V? {
        val encodedKey = encodeKey(key)
        val encodedValue = encodeValue(value)
        val write = beginLocalWrite()
        val putWrite: LocalWrite
        val previous = lock.write {
            putWrite = write.forPut(map[key], value, encodedValue)
            map.put(key, value)
        }

        notifyListeners(SyncMapChange.Put(key, value, previous))

        writeToRemoteAwait(putWrite, PUT_SCRIPT, EVENT_PUT, encodedKey, encodedValue)

        return previous
    }

    override suspend fun removeAndAwait(key: K): V? {
        val encodedKey = encodeKey(key)
        val write = beginLocalWrite()
        val old = lock.write {
            map.remove(key)
        } ?: return null

        notifyListeners(SyncMapChange.Removed(key, old))

        writeToRemoteAwait(write, REMOVE_SCRIPT, EVENT_REMOVE, encodedKey)

        return old
    }

    override suspend fun removeIfAndAwait(
        predicate: (K, V) -> Boolean,
    ): Boolean {
        val write = beginLocalWrite()
        val encodedKeys = resyncOnFailure { removeLocally(predicate) } ?: return false

        writeBatchToRemoteAwait(write, REMOVE_MANY_SCRIPT, EVENT_REMOVE, *encodedKeys)

        return true
    }

    override suspend fun clearAndAwait() {
        val write = beginLocalWrite()
        val hadEntries = lock.write {
            val had = map.isNotEmpty()
            map.clear()
            had
        }

        if (!hadEntries) {
            return
        }

        notifyListeners(SyncMapChange.Cleared)

        writeToRemoteAwait(write, CLEAR_SCRIPT, EVENT_CLEAR)
    }

    override suspend fun replaceIfEqualsRemote(key: K, expectedValue: V, newValue: V): Boolean {
        return replaceIfEqualsRemoteEncoded(
            encodeKey(key),
            encodeValue(expectedValue),
            encodeValue(newValue),
        )
    }

    override suspend fun removeIfEqualsRemote(key: K, expectedValue: V): Boolean {
        return removeIfEqualsRemoteEncoded(encodeKey(key), encodeValue(expectedValue))
    }

    override suspend fun containsKeyRemote(key: K): Boolean {
        return asyncMap.containsKeyAsync(encodeKey(key)).awaitPresentReply()
    }

    override suspend fun sizeRemote(): Int = asyncMap.sizeAsync().awaitPresentReply()

    override suspend fun snapshotRemote(): HashMap<K, V> {
        return decodeSnapshot(readRemoteSnapshot().awaitSingle().value)
    }

    override suspend fun putRemote(key: K, value: V): V? {
        val result = writeToRemoteWithPayloadAwait(
            PUT_REMOTE_SCRIPT,
            EVENT_PUT,
            encodeKey(key),
            encodeValue(value),
        )

        val event = result.event ?: return value

        return event.payloadOrNull(2)?.let(::decodeValue)
    }

    override suspend fun putIfAbsentRemote(key: K, value: V): V? {
        return putIfAbsentRemoteEncoded(encodeKey(key), encodeValue(value))?.let(::decodeValue)
    }

    override suspend fun removeRemote(key: K): V? {
        val result = writeToRemoteWithPayloadAwait(
            REMOVE_REMOTE_SCRIPT,
            EVENT_REMOVE,
            encodeKey(key),
        )

        return result.event?.payload(1)?.let(::decodeValue)
    }

    override suspend fun clearRemote() {
        writeToRemoteAndApplyAwait(CLEAR_SCRIPT, EVENT_CLEAR)
    }

    override suspend fun computeRemote(key: K, remapping: (K, V?) -> V?): V? {
        val encodedKey = encodeKey(key)

        while (true) {
            val encodedCurrent = asyncMap.getAsync(encodedKey).awaitReply()
            val next = remapping(key, encodedCurrent?.let(::decodeValue))
            val encodedNext = next?.let(::encodeValue)

            val done = when {
                encodedCurrent == null ->
                    encodedNext == null || putIfAbsentRemoteEncoded(encodedKey, encodedNext) == null

                encodedNext == null -> removeIfEqualsRemoteEncoded(encodedKey, encodedCurrent)
                else -> replaceIfEqualsRemoteEncoded(encodedKey, encodedCurrent, encodedNext)
            }

            if (done) return next
        }
    }

    /**
     * @return the encoded value Redis already held, or `null` if [encodedValue] was stored
     */
    private suspend fun putIfAbsentRemoteEncoded(
        encodedKey: String,
        encodedValue: String,
    ): String? {
        val result = writeToRemoteWithPayloadAwait(
            PUT_IF_ABSENT_SCRIPT,
            EVENT_PUT,
            encodedKey,
            encodedValue,
        )
        if (result.event != null) return null

        return result.extra
            ?: error("Malformed put-if-absent result for SyncMap '$id': missing existing value")
    }

    private suspend fun replaceIfEqualsRemoteEncoded(
        encodedKey: String,
        encodedExpected: String,
        encodedNew: String,
    ): Boolean {
        return writeToRemoteAndApplyAwait(
            REPLACE_IF_EQUALS_SCRIPT,
            EVENT_PUT,
            encodedKey,
            encodedExpected,
            encodedNew,
            payload = joinPayload(encodedKey, encodedNew, encodedExpected),
        )
    }

    private suspend fun removeIfEqualsRemoteEncoded(
        encodedKey: String,
        encodedExpected: String,
    ): Boolean {
        return writeToRemoteAndApplyAwait(
            REMOVE_IF_EQUALS_SCRIPT,
            EVENT_REMOVE,
            encodedKey,
            encodedExpected,
        )
    }

    override fun overrideFromRemote(
        raw: SimpleVersionedSnapshot<Map<String, String>>,
    ): Sequence<SyncMapChange<K, V>> {
        val current = decodeSnapshot(raw.value)
        val previous = lock.write {
            val previous = HashMap(map)
            map.clear()
            map.putAll(current)
            previous
        }

        return changesBetween(previous = previous, current = current)
    }

    /**
     * Returns a removal for every key that only [previous] holds, and a put for every entry of
     * [current] whose key [previous] lacks or maps to a value with another encoding.
     */
    private fun changesBetween(
        previous: Map<K, V>,
        current: Map<K, V>,
    ): Sequence<SyncMapChange<K, V>> {
        return sequence {
            for ((key, value) in previous) {
                if (key !in current) {
                    yield(SyncMapChange.Removed(key, value))
                }
            }

            for ((key, value) in current) {
                val old = previous[key]

                if (old == null || encodeValue(old) != encodeValue(value)) {
                    yield(SyncMapChange.Put(key, new = value, old = old))
                }
            }
        }
    }

    private fun decodeSnapshot(raw: Map<String, String>): HashMap<K, V> {
        val decoded = HashMap<K, V>(raw.size)

        for ((encodedKey, encodedValue) in raw) {
            val key = decodeReadable(
                entry = { "key of field '$encodedKey'" },
                decode = { decodeKey(encodedKey) },
            ) ?: continue
            val value = decodeReadable(
                entry = { "value of field '$encodedKey'" },
                decode = { decodeValue(encodedValue) },
            ) ?: continue

            decoded[key] = value
        }

        return decoded
    }

    override fun onStreamEvent(type: String, data: StreamEventData) {
        when (type) {
            EVENT_PUT -> onPutEvent(data)
            EVENT_REMOVE -> onRemoveEvent(data)
            EVENT_CLEAR -> onCleared(data)
            else -> log.atWarning()
                .log("Unknown message type '$type' received from SyncMap '$id'")
        }
    }

    private fun onPutEvent(data: StreamEventData) {
        val encodedKey = data.payload(0)
        val encodedVal = data.payload(1)
        val encodedOldVal = data.payloadOrNull(2)

        val decodedKey = decodeKey(encodedKey)
        val decodedVal = decodeValue(encodedVal)
        val decodedOldVal = encodedOldVal?.let { decodeValue(it) }

        val ok = lock.write {
            val cur = map[decodedKey]

            if (encodedOldVal == null) {
                if (cur != null) {
                    return@write false
                }
            } else {
                if (cur == null) {
                    return@write false
                }

                if (encodeValue(cur) != encodedOldVal) {
                    return@write false
                }
            }

            map[decodedKey] = decodedVal
            true
        }

        if (!ok) return requestResync()

        notifyListeners(SyncMapChange.Put(decodedKey, decodedVal, decodedOldVal))
    }

    private fun onRemoveEvent(data: StreamEventData) {
        val encodedKey = data.payload(0)
        val encodedOldVal = data.payload(1)

        val decodedKey = decodeKey(encodedKey)
        val decodedOldVal = decodeValue(encodedOldVal)

        val ok = lock.write {
            val current = map[decodedKey]
                ?: return@write false

            if (encodeValue(current) != encodedOldVal) {
                return@write false
            }

            map.remove(decodedKey)
            true
        }
        if (!ok) return requestResync()

        notifyListeners(SyncMapChange.Removed(decodedKey, decodedOldVal))
    }

    @Suppress("UNUSED_PARAMETER")
    private fun onCleared(data: StreamEventData) {
        val had = lock.write {
            val h = map.isNotEmpty()
            map.clear()
            h
        }

        if (had) {
            notifyListeners(SyncMapChange.Cleared)
        }
    }

    private fun encodeKey(key: K): String = keyCodec.encode(key)
    private fun decodeKey(raw: String): K = keyCodec.decode(raw)
    private fun encodeValue(value: V): String = valueCodec.encode(value)
    private fun decodeValue(raw: String): V = valueCodec.decode(raw)

    private object CodecDescriptor {
        fun of(
            keyCodec: SyncValueCodec<*>,
            valueCodec: SyncValueCodec<*>,
        ): String? {
            val key = keyCodec.descriptor
            val value = valueCodec.descriptor
            if (key == null && value == null) return null

            return "map:${key ?: "json"}:${value ?: "json"}"
        }
    }
}
