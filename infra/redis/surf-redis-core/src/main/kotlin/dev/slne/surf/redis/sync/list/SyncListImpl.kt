package dev.slne.surf.redis.sync.list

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
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.time.Duration

class SyncListImpl<T : Any> internal constructor(
    api: RedisApi,
    id: String,
    ttl: Duration,
    private val elementCodec: SyncValueCodec<T>,
) : AbstractStreamSyncStructure<SyncListChange<T>, SimpleVersionedSnapshot<List<String>>>(
    api,
    id,
    ttl,
    Scripts,
    NAMESPACE,
    elementCodec.descriptor,
), SyncList<T> {

    companion object {
        private val log = logger()
        private const val NAMESPACE = AbstractSyncStructure.NAMESPACE + "list:"

        private const val EVENT_ADDED = "A"
        private const val EVENT_REMOVED = "R"
        private const val EVENT_REMOVED_AT = "RA"
        private const val EVENT_SET_AT = "S"
        private const val EVENT_CLEARED = "C"

        private const val APPEND_SCRIPT = "append"
        private const val REMOVE_FIRST_SCRIPT = "remove-first"
        private const val REMOVE_AT_SCRIPT = "remove-at"
        private const val SET_AT_SCRIPT = "set-at"
        private const val REMOVE_MANY_SCRIPT = "remove-many"
        private const val CLEAR_SCRIPT = "clear"
        private const val SNAPSHOT_SCRIPT = "snapshot"
        private const val APPEND_REMOTE_SCRIPT = "append-remote"
        private const val SET_AT_REMOTE_SCRIPT = "set-at-remote"
        private const val REMOVE_AT_REMOTE_SCRIPT = "remove-at-remote"

        private object Scripts : LuaScriptRegistry("lua/sync/list") {
            init {
                load(APPEND_SCRIPT)
                load(REMOVE_FIRST_SCRIPT)
                load(REMOVE_AT_SCRIPT)
                load(SET_AT_SCRIPT)
                load(REMOVE_MANY_SCRIPT)
                load(CLEAR_SCRIPT)
                load(SNAPSHOT_SCRIPT)
                load(APPEND_REMOTE_SCRIPT)
                load(SET_AT_REMOTE_SCRIPT)
                load(REMOVE_AT_REMOTE_SCRIPT)
            }
        }
    }

    private val list = ArrayList<T>()
    private val unreadable = UnreadableIndices()

    // Counter for unique removal tombstones.
    private val tombstoneSeq = AtomicLong(0L)
    private val remoteList by lazy {
        api.rawRedissonReactive.getList<String>(dataKey, StringCodec.INSTANCE)
    }
    private val asyncList by lazy {
        api.rawRedisson.getList<String>(dataKey, StringCodec.INSTANCE)
    }

    override fun init(): Mono<Void> {
        return super.init()
            .doOnSuccess {
                trackDisposable(RedisExpirableUtils.refreshContinuously(ttl, remoteList))
            }
            .then()
    }

    override fun registerListeners0(): List<Mono<Int>> {
        return listOf(
            remoteList.addListener(DeletedObjectListener { requestResync() }),
            remoteList.addListener(ExpiredObjectListener { requestResync() }),
        )
    }

    override fun snapshot(): ArrayList<T> = lock.read { ArrayList(list) }
    override fun size(): Int = lock.read { list.size }
    override fun get(index: Int): T = lock.read { list[index] }
    override fun contains(element: T): Boolean = lock.read { list.contains(element) }

    override fun add(element: T) {
        val write = beginLocalWrite()
        val encoded = encodeValue(element)
        val index = lock.write {
            list.add(element)
            list.lastIndex
        }

        notifyListeners(SyncListChange.Added(index, element))
        writeToRemote(write, APPEND_SCRIPT, EVENT_ADDED, encoded)
    }

    override fun remove(element: T): Boolean {
        val encoded = encodeValue(element)
        val write = beginLocalWrite()
        val removed = lock.write { removeFirstEncoded(encoded) } ?: return false

        notifyListeners(SyncListChange.Removed(removed))
        writeToRemote(write, REMOVE_FIRST_SCRIPT, EVENT_REMOVED, encoded)

        return true
    }

    /**
     * Removes and returns the first element that encodes to [encoded], which is the occurrence
     * Redis removes, or returns `null` when no element does.
     *
     * The caller holds the write lock.
     */
    private fun removeFirstEncoded(encoded: String): T? {
        val index = list.indexOfFirst { element -> encodeValue(element) == encoded }

        return if (index < 0) null else removeFromView(index).value
    }

    /**
     * Removes the element at [viewIndex], which Redis removes as well, from the local view.
     *
     * The caller holds the write lock.
     *
     * @return the removed element with its Redis index
     */
    private fun removeFromView(viewIndex: Int): IndexedValue<T> {
        val removed = list.removeAt(viewIndex)
        val redisIndex = unreadable.toRedisIndex(viewIndex)
        unreadable.onRemoved(redisIndex)

        return IndexedValue(index = redisIndex, value = removed)
    }

    override fun removeAt(index: Int): T {
        val write = beginLocalWrite()
        val (redisIndex, old) = lock.write { removeFromView(index) }

        notifyListeners(SyncListChange.RemovedAt(index, old))

        writeToRemote(
            write,
            REMOVE_AT_SCRIPT,
            EVENT_REMOVED_AT,
            redisIndex.toString(),
            encodeValue(old),
            newTombstone(),
        )

        return old
    }

    private fun newTombstone(): String = "\u0001rm@${tombstoneSeq.getAndIncrement()}-$instanceId"

    override fun set(index: Int, element: T): T {
        val encoded = encodeValue(element)
        val write = beginLocalWrite()
        val (redisIndex, old) = lock.write { setInView(index, element) }

        notifyListeners(SyncListChange.Updated(index, element, old))

        writeToRemote(
            write,
            SET_AT_SCRIPT,
            EVENT_SET_AT,
            redisIndex.toString(),
            encodeValue(old),
            encoded,
        )

        return old
    }

    /**
     * Replaces the element at [viewIndex] in the local view.
     *
     * The caller holds the write lock.
     *
     * @return the replaced element with its Redis index
     */
    private fun setInView(viewIndex: Int, element: T): IndexedValue<T> {
        val old = list.set(viewIndex, element)

        return IndexedValue(index = unreadable.toRedisIndex(viewIndex), value = old)
    }

    override fun removeIf(predicate: (T) -> Boolean): Boolean {
        val write = beginLocalWrite()
        val removal = resyncOnFailure { removeLocally(predicate) } ?: return false

        writeBatchToRemote(write, REMOVE_MANY_SCRIPT, EVENT_REMOVED, *removal.encodedValues)
        resyncOnKeptDuplicate(removal)

        return true
    }

    /**
     * Requests a resync when Redis may have removed another occurrence than the local view did.
     */
    private fun resyncOnKeptDuplicate(removal: Removal) {
        if (removal.hasKeptDuplicateInFront) {
            requestResync()
        }
    }

    /**
     * Removes every element that matches [predicate] from the local view and notifies the
     * listeners of each removal.
     *
     * @return the removal to repeat in Redis, or `null` when no element matched
     */
    private fun removeLocally(predicate: (T) -> Boolean): Removal? {
        val removedElements = ArrayList<T>()
        val keptInFront = lock.write {
            val iterator = list.iterator()
            var keptCount = 0
            var keptBeforeLastRemoved = 0

            while (iterator.hasNext()) {
                val element = iterator.next()

                if (predicate(element)) {
                    iterator.remove()
                    unreadable.onRemoved(unreadable.toRedisIndex(keptCount))
                    removedElements.add(element)
                    keptBeforeLastRemoved = keptCount
                } else {
                    keptCount++
                }
            }

            ArrayList(list.subList(0, keptBeforeLastRemoved))
        }

        if (removedElements.isEmpty()) return null

        val encodedValues = Array(removedElements.size) { index ->
            encodeValue(removedElements[index])
        }
        val removal = Removal(
            encodedValues = encodedValues,
            hasKeptDuplicateInFront = hasRemovedEncoding(keptInFront, encodedValues),
        )

        for (element in removedElements) {
            notifyListeners(SyncListChange.Removed(element))
        }

        return removal
    }

    private fun hasRemovedEncoding(keptElements: List<T>, encodedRemoved: Array<String>): Boolean {
        if (keptElements.isEmpty()) return false

        val removedEncodings = HashSet(encodedRemoved.asList())

        return keptElements.any { element -> encodeValue(element) in removedEncodings }
    }

    override fun clear() {
        val write = beginLocalWrite()
        val had = lock.write { clearView() }
        if (!had) return

        notifyListeners(SyncListChange.Cleared)
        writeToRemote(write, CLEAR_SCRIPT, EVENT_CLEARED)
    }

    /**
     * Empties the local view ahead of a write that deletes the Redis list. A view without elements
     * stays as it is, because the caller then sends no write.
     *
     * The caller holds the write lock.
     *
     * @return whether the view held an element
     */
    private fun clearView(): Boolean {
        if (list.isEmpty()) return false

        list.clear()
        unreadable.clear()

        return true
    }

    override suspend fun removeAtAndAwait(index: Int): T {
        val write = beginLocalWrite()
        val (redisIndex, old) = lock.write { removeFromView(index) }

        notifyListeners(SyncListChange.RemovedAt(index, old))

        val version = writeToRemoteAwait(
            write,
            REMOVE_AT_SCRIPT,
            EVENT_REMOVED_AT,
            redisIndex.toString(),
            encodeValue(old),
            newTombstone(),
        )

        if (version < 0L) {
            throw ConcurrentModificationException(
                "Remote SyncList '$id' no longer matched local state at index $index",
            )
        }

        return old
    }

    override fun loadFromRemote0(): Mono<SimpleVersionedSnapshot<List<String>>> {
        return readAtomicSnapshot(SNAPSHOT_SCRIPT)
            .map { raw ->
                require(raw.isNotEmpty()) {
                    "Empty snapshot result for SyncList '$id'"
                }

                val version = raw.last().toString().toLong()
                val values = ArrayList<String>(raw.size - 1)

                for (index in 0 until raw.lastIndex) {
                    values.add(raw[index].toString())
                }

                SimpleVersionedSnapshot(values, version)
            }
    }

    override suspend fun setAndAwait(
        index: Int,
        element: T,
    ): T {
        val encoded = encodeValue(element)
        val write = beginLocalWrite()
        val (redisIndex, old) = lock.write { setInView(index, element) }

        notifyListeners(SyncListChange.Updated(index, element, old))

        val version = writeToRemoteAwait(
            write,
            SET_AT_SCRIPT,
            EVENT_SET_AT,
            redisIndex.toString(),
            encodeValue(old),
            encoded,
        )

        if (version < 0L) {
            throw ConcurrentModificationException(
                "Remote SyncList '$id' no longer matched local state at index $index",
            )
        }

        return old
    }

    override suspend fun addAndAwait(element: T) {
        val write = beginLocalWrite()
        val encoded = encodeValue(element)

        val index = lock.write {
            list.add(element)
            list.lastIndex
        }

        notifyListeners(SyncListChange.Added(index, element))

        writeToRemoteAwait(write, APPEND_SCRIPT, EVENT_ADDED, encoded)
    }

    override suspend fun removeAndAwait(element: T): Boolean {
        val encoded = encodeValue(element)
        val write = beginLocalWrite()
        val removed = lock.write { removeFirstEncoded(encoded) } ?: return false

        notifyListeners(SyncListChange.Removed(removed))

        writeToRemoteAwait(write, REMOVE_FIRST_SCRIPT, EVENT_REMOVED, encoded)

        return true
    }

    override suspend fun clearAndAwait() {
        val write = beginLocalWrite()
        val hadElements = lock.write { clearView() }

        if (!hadElements) {
            return
        }

        notifyListeners(SyncListChange.Cleared)

        writeToRemoteAwait(write, CLEAR_SCRIPT, EVENT_CLEARED)
    }

    override suspend fun removeIfAndAwait(predicate: (T) -> Boolean): Boolean {
        val write = beginLocalWrite()
        val removal = resyncOnFailure { removeLocally(predicate) } ?: return false

        try {
            writeBatchToRemoteAwait(
                write,
                REMOVE_MANY_SCRIPT,
                EVENT_REMOVED,
                *removal.encodedValues,
            )
        } finally {
            resyncOnKeptDuplicate(removal)
        }

        return true
    }

    override fun overrideFromRemote(
        raw: SimpleVersionedSnapshot<List<String>>,
    ): Sequence<SyncListChange<T>> {
        val unreadableIndices = ArrayList<Int>()
        val current = decodeSnapshot(raw.value, onUnreadable = unreadableIndices::add)
        val previous = lock.write {
            val previous = ArrayList(list)
            list.clear()
            list.addAll(current)
            unreadable.replaceWith(unreadableIndices)
            previous
        }

        return syncListChanges(previous = previous, current = current, encode = ::encodeValue)
    }

    /**
     * Returns the readable elements of [raw] and calls [onUnreadable] with the index of every other
     * one, in ascending order.
     */
    private fun decodeSnapshot(
        raw: List<String>,
        onUnreadable: (index: Int) -> Unit = {},
    ): ArrayList<T> {
        val decoded = ArrayList<T>(raw.size)

        for ((index, encoded) in raw.withIndex()) {
            val element = decodeReadable(
                entry = { "element at index $index" },
                decode = { decodeValue(encoded) },
            )

            if (element == null) {
                onUnreadable(index)
            } else {
                decoded.add(element)
            }
        }

        return decoded
    }

    override suspend fun getRemote(index: Int): T? {
        requireNonNegative(index)

        return asyncList.getAsync(index).awaitReply()?.let(::decodeValue)
    }

    override suspend fun containsRemote(element: T): Boolean {
        return asyncList.containsAsync(encodeValue(element)).awaitPresentReply()
    }

    override suspend fun sizeRemote(): Int {
        return asyncList.sizeAsync().awaitPresentReply()
    }

    override suspend fun snapshotRemote(): ArrayList<T> {
        return decodeSnapshot(readRemoteSnapshot().awaitSingle().value)
    }

    override suspend fun addRemote(element: T) {
        writeToRemoteWithPayloadAwait(APPEND_REMOTE_SCRIPT, EVENT_ADDED, encodeValue(element))
    }

    override suspend fun setRemote(index: Int, element: T): T? {
        requireNonNegative(index)
        val result = writeToRemoteWithPayloadAwait(
            SET_AT_REMOTE_SCRIPT,
            EVENT_SET_AT,
            index.toString(),
            encodeValue(element),
        )

        return result.event?.payload(1)?.let(::decodeValue)
    }

    override suspend fun removeRemote(element: T): Boolean {
        return writeToRemoteAndApplyAwait(REMOVE_FIRST_SCRIPT, EVENT_REMOVED, encodeValue(element))
    }

    override suspend fun removeAtRemote(index: Int): T? {
        requireNonNegative(index)
        val result = writeToRemoteWithPayloadAwait(
            REMOVE_AT_REMOTE_SCRIPT,
            EVENT_REMOVED_AT,
            index.toString(),
            newTombstone(),
        )

        return result.event?.payload(1)?.let(::decodeValue)
    }

    override suspend fun clearRemote() {
        writeToRemoteAndApplyAwait(CLEAR_SCRIPT, EVENT_CLEARED)
    }

    private fun requireNonNegative(index: Int) {
        require(index >= 0) { "Index must not be negative: $index" }
    }

    override fun onStreamEvent(type: String, data: StreamEventData) {
        when (type) {
            EVENT_ADDED -> onAdded(data)
            EVENT_REMOVED -> onRemoved(data)
            EVENT_REMOVED_AT -> onRemovedAt(data)
            EVENT_SET_AT -> onSetAt(data)
            EVENT_CLEARED -> onCleared(data)
            else -> log.atWarning()
                .log("Unknown message type '$type' received from SyncList '$id'")
        }
    }

    private fun onAdded(data: StreamEventData) {
        val idx = data.payload(0).toIntOrNull() ?: return

        val encoded = data.payload(1)

        val element = decodeValue(encoded)
        val viewIndex = lock.write { insertIntoView(idx, element) } ?: return requestResync()

        notifyListeners(SyncListChange.Added(viewIndex, element))
    }

    /**
     * Inserts [element], which Redis holds at [redisIndex], into the local view.
     *
     * The caller holds the write lock.
     *
     * @return the view index of the element, or `null` when the view cannot hold it there
     */
    private fun insertIntoView(redisIndex: Int, element: T): Int? {
        if (redisIndex < 0) return null

        val viewIndex = unreadable.toViewIndex(redisIndex)
        if (viewIndex > list.size) return null

        list.add(viewIndex, element)
        unreadable.onInserted(redisIndex)

        return viewIndex
    }

    /**
     * Returns the view index of the element that Redis holds at [redisIndex] when it equals
     * [expected], and `null` otherwise.
     *
     * The caller holds the write lock.
     */
    private fun findInView(redisIndex: Int, expected: T): Int? {
        if (redisIndex < 0 || redisIndex in unreadable) return null

        val viewIndex = unreadable.toViewIndex(redisIndex)
        if (viewIndex >= list.size || list[viewIndex] != expected) return null

        return viewIndex
    }

    private fun onRemoved(data: StreamEventData) {
        val encoded = data.payload(0)
        val removed = lock.write { removeFirstEncoded(encoded) } ?: return requestResync()

        notifyListeners(SyncListChange.Removed(removed))
    }

    private fun onRemovedAt(data: StreamEventData) {
        val idx = data.payload(0).toIntOrNull() ?: return

        val oldEncoded = data.payload(1)

        val old = decodeValue(oldEncoded)
        val viewIndex = lock.write {
            val found = findInView(redisIndex = idx, expected = old)
            if (found != null) {
                removeFromView(found)
            }
            found
        }

        if (viewIndex == null) return requestResync()

        notifyListeners(SyncListChange.RemovedAt(viewIndex, old))
    }

    private fun onSetAt(data: StreamEventData) {
        val idx = data.payload(0).toIntOrNull() ?: return

        val oldEnc = data.payload(1)
        val newEnc = data.payload(2)

        val newVal = decodeValue(newEnc)
        val oldVal = decodeValue(oldEnc)

        val viewIndex = lock.write {
            val found = findInView(redisIndex = idx, expected = oldVal)
            if (found != null) {
                list[found] = newVal
            }
            found
        }

        if (viewIndex == null) return requestResync()

        notifyListeners(SyncListChange.Updated(viewIndex, newVal, oldVal))
    }

    @Suppress("UNUSED_PARAMETER")
    private fun onCleared(data: StreamEventData) {
        val had = lock.write {
            val h = list.isNotEmpty()
            list.clear()
            unreadable.clear()
            h
        }

        if (had) {
            notifyListeners(SyncListChange.Cleared)
        }
    }

    private fun encodeValue(value: T) = elementCodec.encode(value)
    private fun decodeValue(value: String) = elementCodec.decode(value)

    /**
     * The encoded values of a local removal, in removal order.
     *
     * [hasKeptDuplicateInFront] is `true` when a kept element in front of the last removed one
     * encodes like a removed element. Redis removes the first occurrence of every value, so it may
     * then remove another occurrence than the local view did.
     */
    private class Removal(val encodedValues: Array<String>, val hasKeptDuplicateInFront: Boolean)
}
