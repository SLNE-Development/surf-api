package dev.slne.surf.redis.sync.set

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.sync.AbstractStreamSyncStructure
import dev.slne.surf.redis.sync.AbstractSyncStructure
import dev.slne.surf.redis.sync.AbstractSyncStructure.SimpleVersionedSnapshot
import dev.slne.surf.redis.sync.SyncValueCodec
import dev.slne.surf.redis.util.LuaScriptRegistry
import dev.slne.surf.redis.util.RedisExpirableUtils
import kotlinx.coroutines.reactor.awaitSingle
import org.redisson.api.DeletedObjectListener
import org.redisson.api.ExpiredObjectListener
import org.redisson.client.codec.StringCodec
import reactor.core.publisher.Mono
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.time.Duration

class SyncSetImpl<T : Any> internal constructor(
    api: RedisApi,
    id: String,
    ttl: Duration,
    private val elementCodec: SyncValueCodec<T>,
) : AbstractStreamSyncStructure<SyncSetChange<T>, SimpleVersionedSnapshot<Set<String>>>(
    api,
    id,
    ttl,
    Scripts,
    NAMESPACE,
    elementCodec.descriptor,
),
    SyncSet<T> {

    companion object {
        private val log = logger()
        private const val NAMESPACE = AbstractSyncStructure.NAMESPACE + "set:"

        private const val EVENT_ADDED = "A"
        private const val EVENT_REMOVED = "R"
        private const val EVENT_CLEARED = "C"

        private const val ADD_SCRIPT = "add"
        private const val REMOVE_SCRIPT = "remove"
        private const val REMOVE_MANY_SCRIPT = "remove-many"
        private const val CLEAR_SCRIPT = "clear"
        private const val SNAPSHOT_SCRIPT = "snapshot"

        private object Scripts : LuaScriptRegistry("lua/sync/set") {
            init {
                load(ADD_SCRIPT)
                load(REMOVE_SCRIPT)
                load(REMOVE_MANY_SCRIPT)
                load(CLEAR_SCRIPT)
                load(SNAPSHOT_SCRIPT)
            }
        }
    }

    private val set = HashSet<T>()

    private val remoteSet by lazy {
        api.rawRedissonReactive.getSet<String>(dataKey, StringCodec.INSTANCE)
    }

    override fun init(): Mono<Void> {
        return super.init()
            .doOnSuccess {
                trackDisposable(RedisExpirableUtils.refreshContinuously(ttl, remoteSet))
            }
            .then()
    }

    override fun registerListeners0(): List<Mono<Int>> {
        return listOf(
            remoteSet.addListener(DeletedObjectListener { requestResync() }),
            remoteSet.addListener(ExpiredObjectListener { requestResync() }),
        )
    }

    override fun unregisterListener(id: Int): Mono<*> = remoteSet.removeListener(id)

    override fun snapshot(): HashSet<T> = lock.read { HashSet(set) }
    override fun size(): Int = lock.read { set.size }
    override fun contains(element: T): Boolean = lock.read { set.contains(element) }

    override fun add(element: T): Boolean {
        val write = beginLocalWrite()
        val added = lock.write { set.add(element) }
        if (!added) return false

        notifyListeners(SyncSetChange.Added(element))
        writeToRemote(write, ADD_SCRIPT, EVENT_ADDED, encodeValue(element))

        return true
    }

    override fun remove(element: T): Boolean {
        val write = beginLocalWrite()
        val removed = lock.write { set.remove(element) }
        if (!removed) return false

        notifyListeners(SyncSetChange.Removed(element))
        writeToRemote(write, REMOVE_SCRIPT, EVENT_REMOVED, encodeValue(element))

        return true
    }

    override fun clear() {
        val write = beginLocalWrite()
        val hadElements = lock.write {
            val had = set.isNotEmpty()
            set.clear()
            had
        }
        if (!hadElements) return

        notifyListeners(SyncSetChange.Cleared)
        writeToRemote(write, CLEAR_SCRIPT, EVENT_CLEARED)
    }

    override fun removeIf(predicate: (T) -> Boolean): Boolean {
        val write = beginLocalWrite()
        val removedElements = lock.write {
            val removed = HashSet<T>()
            val iterator = set.iterator()

            while (iterator.hasNext()) {
                val element = iterator.next()

                if (predicate(element)) {
                    iterator.remove()
                    removed.add(element)
                }
            }

            removed
        }

        if (removedElements.isEmpty()) return false

        for (element in removedElements) {
            notifyListeners(SyncSetChange.Removed(element))
        }

        val iter = removedElements.iterator()
        val encoded = Array(removedElements.size) { encodeValue(iter.next()) }

        removeRemoteMany(write, encoded)

        return true
    }

    override suspend fun addAndAwait(element: T): Boolean {
        val write = beginLocalWrite()
        val added = lock.write {
            set.add(element)
        }

        if (!added) {
            return false
        }

        notifyListeners(SyncSetChange.Added(element))

        writeToRemoteAwait(
            write,
            ADD_SCRIPT,
            EVENT_ADDED,
            encodeValue(element),
        ).awaitSingle()

        return true
    }

    override suspend fun removeAndAwait(element: T): Boolean {
        val write = beginLocalWrite()
        val removed = lock.write {
            set.remove(element)
        }

        if (!removed) {
            return false
        }

        notifyListeners(SyncSetChange.Removed(element))

        writeToRemoteAwait(
            write,
            REMOVE_SCRIPT,
            EVENT_REMOVED,
            encodeValue(element),
        ).awaitSingle()

        return true
    }

    override suspend fun removeIfAndAwait(
        predicate: (T) -> Boolean,
    ): Boolean {
        val write = beginLocalWrite()
        val removedElements = lock.write {
            val removed = HashSet<T>()
            val iterator = set.iterator()

            while (iterator.hasNext()) {
                val element = iterator.next()

                if (predicate(element)) {
                    iterator.remove()
                    removed.add(element)
                }
            }

            removed
        }

        if (removedElements.isEmpty()) {
            return false
        }

        for (element in removedElements) {
            notifyListeners(SyncSetChange.Removed(element))
        }

        val iterator = removedElements.iterator()
        val encoded = Array(removedElements.size) {
            encodeValue(iterator.next())
        }

        writeBatchToRemoteAwait(
            write,
            REMOVE_MANY_SCRIPT,
            EVENT_REMOVED,
            *encoded,
        ).awaitSingle()

        return true
    }

    override suspend fun clearAndAwait() {
        val write = beginLocalWrite()
        val hadElements = lock.write {
            val had = set.isNotEmpty()
            set.clear()
            had
        }

        if (!hadElements) {
            return
        }

        notifyListeners(SyncSetChange.Cleared)

        writeToRemoteAwait(
            write,
            CLEAR_SCRIPT,
            EVENT_CLEARED,
        ).awaitSingle()
    }

    override suspend fun containsRemote(element: T): Boolean {
        return remoteSet.contains(encodeValue(element)).awaitSingle()
    }

    override suspend fun sizeRemote(): Int = remoteSet.size().awaitSingle()

    override suspend fun snapshotRemote(): HashSet<T> {
        return decodeSnapshot(pullRemoteSnapshot().awaitSingle().value)
    }

    override suspend fun addRemote(element: T): Boolean {
        return writeToRemoteAndApplyAwait(ADD_SCRIPT, EVENT_ADDED, encodeValue(element))
    }

    override suspend fun removeRemote(element: T): Boolean {
        return writeToRemoteAndApplyAwait(REMOVE_SCRIPT, EVENT_REMOVED, encodeValue(element))
    }

    override suspend fun clearRemote() {
        writeToRemoteAndApplyAwait(CLEAR_SCRIPT, EVENT_CLEARED)
    }

    private fun removeRemoteMany(write: LocalWrite, encodedValues: Array<String>) {
        writeBatchToRemote(write, REMOVE_MANY_SCRIPT, EVENT_REMOVED, *encodedValues)
    }

    override fun onStreamEvent(type: String, data: StreamEventData) {
        when (type) {
            EVENT_ADDED -> onAddedEvent(data)
            EVENT_REMOVED -> onDeletedEvent(data)
            EVENT_CLEARED -> onClearEvent(data)
            else -> log.atWarning()
                .log("Unknown event type '$type' for SyncSet '$id'")
        }
    }

    private fun onAddedEvent(data: StreamEventData) {
        val encoded = data.payload(0)
        val decoded = decodeValue(encoded)

        val added = lock.write { set.add(decoded) }

        if (!added) return requestResync()

        notifyListeners(SyncSetChange.Added(decoded))
    }

    private fun onDeletedEvent(data: StreamEventData) {
        val encoded = data.payload(0)
        val decoded = decodeValue(encoded)

        val removed = lock.write { set.remove(decoded) }

        if (!removed) return requestResync()

        notifyListeners(SyncSetChange.Removed(decoded))
    }

    @Suppress("UNUSED_PARAMETER")
    private fun onClearEvent(data: StreamEventData) {
        val hadElements = lock.write {
            val had = set.isNotEmpty()
            set.clear()
            had
        }

        if (hadElements) {
            notifyListeners(SyncSetChange.Cleared)
        }
    }

    override fun loadFromRemote0(): Mono<SimpleVersionedSnapshot<Set<String>>> {
        return readAtomicSnapshot(SNAPSHOT_SCRIPT)
            .map { raw ->
                require(raw.isNotEmpty()) {
                    "Empty snapshot result for SyncSet '$id'"
                }

                val version = raw.last().toString().toLong()
                val values = HashSet<String>(raw.size - 1)

                for (index in 0 until raw.lastIndex) {
                    values.add(raw[index].toString())
                }

                SimpleVersionedSnapshot(values, version)
            }
    }

    override fun overrideFromRemote(raw: SimpleVersionedSnapshot<Set<String>>) {
        val decoded = decodeSnapshot(raw.value)
        lock.write {
            set.clear()
            set.addAll(decoded)
        }
        super.overrideFromRemote(raw)
    }

    private fun decodeSnapshot(raw: Set<String>): HashSet<T> {
        return raw.mapTo(HashSet(raw.size), ::decodeValue)
    }

    private fun encodeValue(value: T) = elementCodec.encode(value)
    private fun decodeValue(value: String) = elementCodec.decode(value)
}
