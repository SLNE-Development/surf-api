package dev.slne.surf.redis.sync.value

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.sync.AbstractStreamSyncStructure
import dev.slne.surf.redis.sync.AbstractSyncStructure
import dev.slne.surf.redis.sync.AbstractSyncStructure.SimpleVersionedSnapshot
import dev.slne.surf.redis.sync.SyncValueCodec
import dev.slne.surf.redis.util.LuaScriptRegistry
import dev.slne.surf.redis.util.RedisExpirableUtils
import dev.slne.surf.redis.util.awaitReply
import kotlinx.coroutines.reactor.awaitSingle
import org.redisson.api.DeletedObjectListener
import org.redisson.api.ExpiredObjectListener
import org.redisson.client.codec.StringCodec
import reactor.core.publisher.Mono
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration

class SyncValueImpl<T : Any> internal constructor(
    api: RedisApi,
    id: String,
    private val valueCodec: SyncValueCodec<T>,
    private val defaultValue: T,
    ttl: Duration,
) : AbstractStreamSyncStructure<SyncValueChange<T>, SimpleVersionedSnapshot<String?>>(
    api,
    id,
    ttl,
    Registry,
    NAMESPACE,
    valueCodec.descriptor,
), SyncValue<T> {

    companion object {
        private val log = logger()
        private const val NAMESPACE = AbstractSyncStructure.NAMESPACE + "value:"

        private const val EVENT_SET = "S"

        private const val SET_SCRIPT = "set"
        private const val SNAPSHOT_SCRIPT = "snapshot"
        private const val COMPARE_AND_SET_SCRIPT = "compare-and-set"
        private const val GET_AND_SET_SCRIPT = "get-and-set"

        private object Registry : LuaScriptRegistry("lua/sync/value") {
            init {
                load(SET_SCRIPT)
                load(SNAPSHOT_SCRIPT)
                load(COMPARE_AND_SET_SCRIPT)
                load(GET_AND_SET_SCRIPT)
            }
        }
    }

    private val bucket by lazy {
        api.rawRedissonReactive.getBucket<String>(dataKey, StringCodec.INSTANCE)
    }
    private val asyncBucket by lazy {
        api.rawRedisson.getBucket<String>(dataKey, StringCodec.INSTANCE)
    }
    private val value = AtomicReference(defaultValue)
    private val encodedDefault = encodeValue(defaultValue)

    override fun init(): Mono<Void> {
        return super.init()
            .doOnSuccess {
                trackDisposable(RedisExpirableUtils.refreshContinuously(ttl, bucket))
            }
            .then()
    }

    override fun registerListeners0(): List<Mono<Int>> {
        return listOf(
            bucket.addListener(ExpiredObjectListener { requestResync() }),
            bucket.addListener(DeletedObjectListener { requestResync() }),
        )
    }

    override fun get(): T = value.get()

    override suspend fun getRemote(): T {
        return decodeSnapshot(readRemoteSnapshot().awaitSingle().value)
    }

    override fun set(newValue: T) {
        val encoded = encodeValue(newValue)
        val write = beginLocalWrite()
        val old = value.getAndSet(newValue)

        notifyListeners(SyncValueChange.Updated(newValue, old))
        writeToRemote(write, SET_SCRIPT, EVENT_SET, encoded)
    }

    override suspend fun setAndAwait(newValue: T) {
        val encoded = encodeValue(newValue)
        val write = beginLocalWrite()
        val old = value.getAndSet(newValue)

        notifyListeners(
            SyncValueChange.Updated(
                newValue,
                old,
            ),
        )

        writeToRemoteAwait(write, SET_SCRIPT, EVENT_SET, encoded)
    }

    override suspend fun compareAndSetRemote(expectedValue: T, newValue: T): Boolean {
        return compareAndSetRemoteEncoded(encodeValue(expectedValue), encodeValue(newValue))
    }

    override suspend fun getAndSetRemote(newValue: T): T {
        val result = writeToRemoteWithPayloadAwait(
            GET_AND_SET_SCRIPT,
            EVENT_SET,
            encodeValue(newValue),
        )

        return decodeOrDefault(result.extra)
    }

    override suspend fun updateAndGetRemote(transform: (T) -> T): T {
        return updateRemote(transform).updated
    }

    override suspend fun getAndUpdateRemote(transform: (T) -> T): T {
        return updateRemote(transform).previous
    }

    private suspend fun updateRemote(transform: (T) -> T): RemoteUpdate<T> {
        while (true) {
            val encodedCurrent = asyncBucket.getAsync().awaitReply()
            val current = decodeOrDefault(encodedCurrent)
            val next = transform(current)

            if (compareAndSetRemoteEncoded(encodedCurrent ?: encodedDefault, encodeValue(next))) {
                return RemoteUpdate(current, next)
            }
        }
    }

    private suspend fun compareAndSetRemoteEncoded(
        encodedExpected: String,
        encodedNew: String,
    ): Boolean {
        return writeToRemoteWithPayloadAwait(
            COMPARE_AND_SET_SCRIPT,
            EVENT_SET,
            encodedExpected,
            encodedNew,
            encodedDefault,
        ).event != null
    }

    private fun decodeOrDefault(encoded: String?): T = encoded?.let(::decodeValue) ?: defaultValue

    /**
     * Returns the value of a snapshot, in which an unreadable value reads as an absent one.
     */
    private fun decodeSnapshot(encoded: String?): T {
        if (encoded == null) return defaultValue

        return decodeReadable(
            entry = { "value" },
            decode = { decodeValue(encoded) },
        ) ?: defaultValue
    }

    override fun onStreamEvent(type: String, data: StreamEventData) {
        when (type) {
            EVENT_SET -> onSetEvent(data)
            else -> log.atWarning()
                .log("Unknown message type '$type' received from SyncValue '$id'")
        }
    }

    /**
     * Applies a SET event, or requests a resync when the local value is not the one the event of
     * another node replaced, or changes while the event is applied.
     */
    private fun onSetEvent(data: StreamEventData) {
        val decoded = decodeValue(data.payload(0))
        val previous = value.get()

        if (data.origin != instanceId && !isReplacedValue(previous, data)) {
            requestResync()

            return
        }

        if (!value.compareAndSet(previous, decoded)) {
            requestResync()

            return
        }

        notifyListeners(SyncValueChange.Updated(new = decoded, old = previous))
    }

    /**
     * Returns whether [local] encodes like the value the SET event [data] replaced. An event
     * without that value replaced an absent key, which reads as the default value.
     */
    private fun isReplacedValue(local: T, data: StreamEventData): Boolean {
        return encodeValue(local) == (data.payloadOrNull(1) ?: encodedDefault)
    }

    override fun loadFromRemote0(): Mono<SimpleVersionedSnapshot<String?>> {
        return readAtomicSnapshot(SNAPSHOT_SCRIPT)
            .map { raw ->
                require(raw.size == 3) {
                    "Malformed snapshot result for SyncValue '$id': $raw"
                }

                val present = when (raw[0].toString()) {
                    "0" -> false
                    "1" -> true
                    else -> error(
                        "Malformed presence flag in SyncValue '$id' snapshot: ${raw[0]}",
                    )
                }

                val snapshotValue = if (present) {
                    raw[1].toString()
                } else {
                    null
                }

                val version = raw[2].toString().toLong()

                SimpleVersionedSnapshot(
                    snapshotValue,
                    version,
                )
            }
    }

    override fun overrideFromRemote(
        raw: SimpleVersionedSnapshot<String?>,
    ): Sequence<SyncValueChange<T>> {
        val current = decodeSnapshot(raw.value)
        val previous = value.getAndSet(current)

        return sequence {
            if (encodeValue(previous) != encodeValue(current)) {
                yield(SyncValueChange.Updated(new = current, old = previous))
            }
        }
    }

    private fun decodeValue(value: String): T = valueCodec.decode(value)
    private fun encodeValue(value: T): String = valueCodec.encode(value)

    private data class RemoteUpdate<T>(val previous: T, val updated: T)
}
