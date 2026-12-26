package dev.slne.surf.redis.sync

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.RedisComponentProvider
import dev.slne.surf.redis.RedisInstance
import dev.slne.surf.redis.sync.AbstractStreamSyncStructure.Companion.FIRST_VERSION
import dev.slne.surf.redis.util.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.annotations.MustBeInvokedByOverriders
import org.redisson.api.RBucketReactive
import org.redisson.api.RScript
import org.redisson.api.RStream
import org.redisson.api.stream.StreamMessageId
import org.redisson.client.codec.StringCodec
import reactor.core.Disposable
import reactor.core.Disposables
import reactor.core.publisher.Mono
import reactor.util.retry.Retry
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.toJavaDuration

abstract class AbstractStreamSyncStructure<L, R : AbstractSyncStructure.VersionedSnapshot>(
    api: RedisApi,
    id: String,
    ttl: Duration,
    scriptRegistry: LuaScriptRegistry,
    structureNamespace: String,
    private val codecDescriptor: String? = null,
) : AbstractSyncStructure<L, R>(api, id, ttl) {
    companion object {
        private val log = logger()

        const val STREAM_FIELD_TYPE = "T"
        const val STREAM_FIELD_MSG = "M"

        private const val MESSAGE_DELIMITER = '\u0000'
        private const val MAX_STREAM_LENGTH = 10_000

        /**
         * The version of the first event after the version key was created.
         */
        private const val FIRST_VERSION = 1L
        private val EMPTY_STREAM_ID = StreamMessageId(0, 0)

        private val WRITES_SETTLE_DELAY = 50.milliseconds
        private const val SETTLE_WARNING_ATTEMPT = 100L
        private val SETTLE_WARNING_WAIT = WRITES_SETTLE_DELAY * SETTLE_WARNING_ATTEMPT.toInt()
    }

    protected val instanceId: String = RedisComponentProvider.instance.createOriginId()

    private val versions = StreamVersionTracker()

    /**
     * Counts the own writes in flight: an optimistic write until Redis answered, a remote write
     * until its event reached the local view.
     *
     * The local view may hold such a write before Redis commits it, so a snapshot is applied only
     * while no own write is in flight.
     */
    private val pendingWrites = InFlightCounter()

    /**
     * Counts the `*Remote` writes of this node whose event is not applied to the local view yet.
     *
     * The tracker may include such a write before the view does, because the poll read its own
     * event first or because the awaiting coroutine has advanced the tracker and not applied the
     * event yet.
     */
    private val remoteApplies = InFlightCounter()

    /**
     * The versions of own events that the poll tracked and no acknowledgement has claimed yet.
     */
    private val unclaimedOwnVersions = ConcurrentHashMap.newKeySet<Long>()

    /**
     * Odd while the poll applies the event of another node, which advances the tracker before it
     * changes the local view, and different after every such event.
     */
    private val foreignEventSeq = AtomicLong(0L)

    private val stream: RStream<String, String> by lazy {
        api.rawRedisson.getStream(streamKey, StringCodec.INSTANCE)
    }

    private val cursorId = AtomicReference(EMPTY_STREAM_ID)
    private val resyncInFlight = AtomicBoolean(false)
    private val resyncRequested = AtomicBoolean(false)

    /**
     * The subscription of the latest resync; [resyncInFlight] admits one at a time.
     *
     * Each resync publishes its holder before it subscribes, so a resync that finishes and starts
     * the next one before its own subscription is stored cannot replace the newer holder.
     */
    private val resyncSubscription = AtomicReference<Disposable?>(null)

    protected val namespace: String = "$structureNamespace${this.id}:"
    protected val dataKey = "${namespace}snapshot"
    protected val versionKey = "${namespace}version"
    protected val streamKey: String = "${namespace}stream"
    private val codecKey: String = "${namespace}codec"

    private val codecBucket: RBucketReactive<String> by lazy {
        api.rawRedissonReactive.getBucket(codecKey, StringCodec.INSTANCE)
    }

    protected val scriptExecutor = LuaScriptExecutor.getInstance(api, scriptRegistry)

    // Pre-computed per-instance constants reused on every Lua script invocation. Reduces
    // per-op allocations of identical Strings / List<Any> wrappers on the hot path.
    private val msgDelimiterStr: String = MESSAGE_DELIMITER.toString()
    private val streamMaxLengthStr: String = MAX_STREAM_LENGTH.toString()
    private val scriptKeys: List<Any> = listOf(dataKey, streamKey, versionKey)

    private val wakeupBus = SyncStreamWakeupBus.getInstance(api)
    private val wakeups = Channel<Unit>(Channel.CONFLATED)

    @MustBeInvokedByOverriders
    override fun init(): Mono<Void> {
        if (isDisposed) return Mono.empty()

        wakeupBus.register(streamKey = streamKey, originId = instanceId, wakeups = wakeups)

        return monoOf { wakeupBus.subscribe() }
            .then(validateCodecConfiguration())
            .then(monoOf { stream.fetchLatestStreamId() })
            .doOnNext { cursorId.set(it) }
            .then(super.init())
            .doOnSuccess {
                trackJob(startPolling())
                trackJob(startRefreshingTtl())
            }
            .then()
    }

    private fun startRefreshingTtl(): Job {
        val codecKeys = codecDescriptor
            ?.let { arrayOf(api.rawRedisson.getBucket<String>(codecKey, StringCodec.INSTANCE)) }
            .orEmpty()

        return RedisExpirableUtils.refreshContinuously(
            ttl,
            stream,
            api.rawRedisson.getAtomicLong(versionKey),
            *codecKeys,
        )
    }

    private fun processStreamEvent(type: String, msg: String) {
        // Parse "version<DELIM>origin<DELIM>payload" without allocating an ArrayList per message.
        val firstDelim = msg.indexOf(MESSAGE_DELIMITER)

        if (firstDelim < 0) {
            log.atWarning()
                .log(
                    "Malformed stream message for type %s: expected at least 2 parts but got 1: %s",
                    type,
                    msg,
                )

            return
        }

        val secondDelim = msg.indexOf(MESSAGE_DELIMITER, firstDelim + 1)

        if (secondDelim < 0) {
            throw IllegalArgumentException(
                "Malformed stream message for type '$type': missing payload delimiter in message: $msg",
            )
        }

        val origin = msg.substring(firstDelim + 1, secondDelim)
        val version = parseVersion(msg, firstDelim)

        if (version == null) {
            log.atWarning()
                .log(
                    "Malformed stream message for type %s: invalid version in message: %s",
                    type,
                    msg,
                )

            return
        }

        if (origin.isBlank()) {
            log.atWarning()
                .log(
                    "Malformed stream message for type %s: empty origin part in message: %s",
                    type,
                    msg,
                )

            return
        }

        val payload = msg.substring(secondDelim + 1)

        if (isVersionRestart(version = version, origin = origin)) {
            requestResync()
        }

        if (origin == instanceId) {
            trackOwnEvent(version)

            return
        }

        applyForeignEvent(type = type, version = version, origin = origin, payload = payload)
    }

    /**
     * Returns whether the poll reads the first event of a version counter that started again
     * because Redis lost the version key.
     *
     * Every event increments the counter, so only the first event after the loss has
     * [FIRST_VERSION]. It then follows an earlier entry of the stream, or it comes from another
     * node although this node already holds a version, for example that of an own write whose
     * event the poll has not read.
     */
    private fun isVersionRestart(version: Long, origin: String): Boolean {
        if (version != FIRST_VERSION) return false

        return cursorId.get() != EMPTY_STREAM_ID ||
            origin != instanceId && versions.current >= FIRST_VERSION
    }

    /**
     * Advances the tracker for an event of this node, and records the version as unclaimed when no
     * acknowledgement had advanced the tracker to it.
     *
     * The version is recorded before the tracker advances, so an acknowledgement that claims it at
     * the same time leaves nothing behind.
     */
    private fun trackOwnEvent(version: Long) {
        if (version > versions.current) {
            unclaimedOwnVersions.add(version)
        }

        if (!applyVersion(version)) {
            unclaimedOwnVersions.remove(version)
        }

        resyncIfOwnEventUnclaimed()
    }

    /**
     * Requests a resync when an event of this node is unclaimed and no own write is in flight that
     * could still claim it. A write closes its slot only after it claimed its versions.
     *
     * Such an event stems from a commit that no answer reported: a write that timed out, or the
     * first run of a script that Redisson sent again.
     */
    private fun resyncIfOwnEventUnclaimed() {
        val stamp = pendingWrites.stamp()

        if (unclaimedOwnVersions.isNotEmpty() && pendingWrites.isQuietSince(stamp)) {
            requestResync()
        }
    }

    /**
     * Advances the tracker to [version] and applies the event of another node to the local view,
     * unless the tracker skips it or reports a gap.
     *
     * [foreignEventSeq] is odd from before the tracker advances until the local view holds the
     * event.
     */
    internal fun applyForeignEvent(type: String, version: Long, origin: String, payload: String) {
        foreignEventSeq.incrementAndGet()

        try {
            if (!applyVersion(version)) return

            onStreamEvent(type, StreamEventData(version, origin, payload))
        } finally {
            foreignEventSeq.incrementAndGet()
        }
    }

    private fun parseVersion(message: String, end: Int): Long? {
        if (end == 0) return null

        var result = 0L

        for (i in 0 until end) {
            val digit = message[i].code - '0'.code
            if (digit !in 0..9 || result > (Long.MAX_VALUE - digit) / 10L) return null

            result = result * 10L + digit
        }

        return result
    }

    private fun validateCodecConfiguration(): Mono<Void> {
        val expected = codecDescriptor
        return codecBucket.get()
            .flatMap { actual ->
                if (expected == null) {
                    Mono.error<Void>(
                        IllegalStateException(
                            "Cannot use JSON encoding for synchronized structure '$id': " +
                                "existing Redis data uses codec '$actual'",
                        ),
                    ).thenReturn(true)
                } else {
                    validateCodecDescriptor(expected, actual).thenReturn(true)
                }
            }
            .switchIfEmpty(
                if (expected == null) {
                    Mono.just(true)
                } else {
                    api.rawRedissonReactive.keys.countExists(dataKey)
                        .flatMap { existingDataKeys ->
                            if (existingDataKeys > 0L) {
                                Mono.error(
                                    IllegalStateException(
                                        "Cannot enable custom codec '$expected' for synchronized structure '$id': " +
                                            "existing Redis data has no codec metadata",
                                    ),
                                )
                            } else {
                                registerCodecDescriptor(codecBucket, expected)
                            }
                        }
                        .thenReturn(true)
                },
            )
            .then()
    }

    private fun registerCodecDescriptor(
        bucket: RBucketReactive<String>,
        descriptor: String,
    ): Mono<Void> {
        val register = if (ttl > Duration.ZERO) {
            bucket.setIfAbsent(descriptor, ttl.toJavaDuration())
        } else {
            bucket.setIfAbsent(descriptor)
        }
        return register.then(bucket.get())
            .switchIfEmpty(
                Mono.error(
                    IllegalStateException(
                        "Codec metadata disappeared while initializing '$id' ($codecKey)",
                    ),
                ),
            )
            .flatMap { actual -> validateCodecDescriptor(descriptor, actual) }
    }

    private fun validateCodecDescriptor(expected: String, actual: String): Mono<Void> {
        return if (actual == expected) {
            Mono.empty()
        } else {
            Mono.error(
                IllegalStateException(
                    "Codec mismatch for synchronized structure '$id': expected '$expected', found '$actual'",
                ),
            )
        }
    }

    protected abstract fun onStreamEvent(type: String, data: StreamEventData)

    /**
     * The state of the local view just before an own optimistic mutation changes it.
     *
     * When Redis acknowledges the write, its version must follow [baseVersion] directly, no
     * snapshot may have replaced the local view since [epoch], and [isViewCurrent] must hold.
     * Otherwise the local order of changes may differ from the order in which Redis committed them,
     * and the structure resyncs.
     *
     * [isViewCurrent] is `false` when, while [baseVersion] was read, the poll was applying an event
     * of another node or a `*Remote` write of this node had not applied its event yet. The tracker
     * may then include a change that the local view does not.
     *
     * [hasChangedView] is `false` for a mutation that leaves the local view as it was. Only such a
     * write may be answered as a no-op without a resync; a no-op answer to any other write shows
     * that Redis held a different state than the local view.
     */
    protected class LocalWrite internal constructor(
        val baseVersion: Long,
        val epoch: Long,
        val isViewCurrent: Boolean,
        val hasChangedView: Boolean = true,
    ) {
        /**
         * Returns this write for a mutation that leaves the local view as it was.
         */
        fun withUnchangedView(): LocalWrite {
            return LocalWrite(
                baseVersion = baseVersion,
                epoch = epoch,
                isViewCurrent = isViewCurrent,
                hasChangedView = false,
            )
        }
    }

    /**
     * Captures the [LocalWrite] for an optimistic mutation.
     *
     * Call it before the mutation changes the local view and pass the result to the
     * [writeToRemote] or [writeBatchToRemote] call that sends the mutation. Every event of
     * another node that the poll applies after this call has a version above
     * [LocalWrite.baseVersion], so a write acknowledged with the version directly after it precedes
     * all of them in the local view as well as in Redis.
     */
    protected fun beginLocalWrite(): LocalWrite {
        val remoteApplyStamp = remoteApplies.stamp()
        val eventSeq = foreignEventSeq.get()
        val epoch = versions.epoch
        val baseVersion = versions.current
        val isViewCurrent = isForeignEventSettledSince(eventSeq) &&
            remoteApplies.isQuietSince(remoteApplyStamp)

        return LocalWrite(baseVersion = baseVersion, epoch = epoch, isViewCurrent = isViewCurrent)
    }

    /**
     * Runs [mutation], which changes the local view ahead of its write or applies a sent write to
     * it, and requests a resync when it throws.
     *
     * A failure between the local change and the send, or between the send and the application,
     * leaves the local view different from Redis, so only a resync restores the committed state.
     */
    protected inline fun <T> resyncOnFailure(mutation: () -> T): T {
        try {
            return mutation()
        } catch (t: Throwable) {
            requestResync()
            throw t
        }
    }

    /**
     * Returns the result of [decode], or `null` when a stored value cannot be decoded, which is
     * logged.
     *
     * Snapshots decode with it, so that one unreadable entry neither fails the first load of the
     * structure nor repeats a resync forever.
     *
     * @param entry names the value within [dataKey] in the log
     */
    protected inline fun <T : Any> decodeReadable(entry: () -> String, decode: () -> T): T? {
        return try {
            decode()
        } catch (e: Exception) {
            logUnreadableEntry(entry(), e)
            null
        }
    }

    protected fun logUnreadableEntry(entry: String, cause: Exception) {
        log.atWarning()
            .withCause(cause)
            .log("Skipping unreadable %s of '%s' (%s)", entry, id, dataKey)
    }

    /**
     * Returns whether no event of another node was half applied when [eventSeq] was read from
     * [foreignEventSeq] and none was applied since.
     */
    private fun isForeignEventSettledSince(eventSeq: Long): Boolean {
        return eventSeq % 2L == 0L && foreignEventSeq.get() == eventSeq
    }

    private fun LocalWrite.isNextCommit(firstVersion: Long): Boolean {
        return isViewCurrent && firstVersion == baseVersion + 1L && epoch == versions.epoch
    }

    /**
     * Sends a mutation script and reconciles [write] with the version Redis acknowledges.
     *
     * The write runs to its end without the caller and counts as in flight until Redis answered or
     * the script failed. A failed script is logged and requests a resync.
     */
    protected fun writeToRemote(
        write: LocalWrite,
        script: String,
        eventType: String,
        vararg values: String,
    ) {
        prepareWrite(write, script, eventType, *values).subscribe({}, {})
    }

    /**
     * Sends a mutation script like [writeToRemote] and awaits the committed version.
     *
     * Cancelling the caller ends only the wait: the write and its reconcile still run to their end.
     */
    protected suspend fun writeToRemoteAwait(
        write: LocalWrite,
        script: String,
        eventType: String,
        vararg values: String,
    ): Long {
        return prepareWrite(write, script, eventType, *values)
            .runDetached()
            .awaitSingle()
    }

    /**
     * Counts [write] as in flight and returns the [Mono] that sends and reconciles it.
     *
     * The caller must subscribe to it, because every resync waits for the write to end.
     */
    private fun prepareWrite(
        write: LocalWrite,
        script: String,
        eventType: String,
        vararg values: String,
    ): Mono<Long> {
        val slot = pendingWrites.begin()

        return executeScript<Long>(script, RScript.ReturnType.LONG, eventType, *values)
            .doOnNext { version ->
                val isResyncNeeded = claimWriteVersion(newVersion = version, write = write)
                finishWrite(slot = slot, isResyncNeeded = isResyncNeeded)
            }
            .resyncOnScriptError(script)
            .doFinally { slot.close() }
    }

    /**
     * Closes the [slot] of an answered write, which has claimed its versions by then, and requests
     * a resync when the acknowledgement or an unclaimed own event calls for one.
     *
     * The slot closes first: a resync requested while it is open waits for it to close.
     */
    private fun finishWrite(slot: InFlightCounter.Slot, isResyncNeeded: Boolean) {
        slot.close()

        if (isResyncNeeded) {
            requestResync()
        } else {
            resyncIfOwnEventUnclaimed()
        }
    }

    /**
     * Subscribes to this [Mono] at once and returns a [Mono] that replays its result.
     */
    @Suppress("CallingSubscribeInNonBlockingScope") // must outlive a cancelled caller
    private fun <T : Any> Mono<T>.runDetached(): Mono<T> {
        val result = cache()
        result.subscribe({}, {})

        return result
    }

    private fun <T : Any> executeScript(
        script: String,
        returnType: RScript.ReturnType,
        eventType: String,
        vararg values: String,
    ): Mono<T> {
        return monoOf {
            scriptExecutor.execute(
                script,
                RScript.Mode.READ_WRITE,
                returnType,
                scriptKeys,
                instanceId,
                msgDelimiterStr,
                streamMaxLengthStr,
                STREAM_FIELD_TYPE,
                STREAM_FIELD_MSG,
                eventType,
                *values,
            )
        }
    }

    private fun <T : Any> Mono<T>.resyncOnScriptError(script: String): Mono<T> {
        return doOnError { throwable ->
            log.atWarning()
                .withCause(throwable)
                .log("Error executing Lua script '$script' for '$id' ($streamKey)")

            requestResync()
        }
    }

    /**
     * Advances the tracker to [newVersion] and claims that version.
     *
     * A `null` [write] is not reconciled. A no-op acknowledgement ([newVersion] `0`) calls for a
     * resync when [write] changed the local view.
     *
     * @return `true` if the caller has to request a resync: the tracker did not reach [newVersion]
     * in order, or [write] was not committed directly after the state it was applied to
     */
    private fun claimWriteVersion(newVersion: Long, write: LocalWrite?): Boolean {
        return when {
            newVersion < 0L -> true
            newVersion == 0L -> write?.hasChangedView == true
            else -> {
                val isGap = versions.apply(newVersion) == StreamVersionTracker.Outcome.RESYNC
                unclaimedOwnVersions.remove(newVersion)
                wakeupBus.publish(streamKey, instanceId)

                isGap || (write != null && !write.isNextCommit(newVersion))
            }
        }
    }

    /**
     * Executes a mutation script that returns `{version, payload, extra?}` and applies the appended
     * event to the local view as this node's own event.
     *
     * A cancelled caller does not stop the write.
     */
    protected suspend fun writeToRemoteWithPayloadAwait(
        script: String,
        eventType: String,
        vararg values: String,
    ): RemoteWriteResult {
        return runRemoteWrite {
            val raw = executeScript<List<Any>>(script, RScript.ReturnType.LIST, eventType, *values)
                .resyncOnScriptError(script)
                .awaitSingle()

            val version = raw.getOrNull(0).asLongOrZero()

            if (claimWriteVersion(newVersion = version, write = null)) {
                requestResync()
            }

            val event = if (version > 0L) {
                StreamEventData(version, instanceId, raw.getOrNull(1)?.toString().orEmpty())
            } else {
                null
            }

            if (event != null) {
                applyOwnEvent(eventType, event)
            }

            RemoteWriteResult(event, raw.getOrNull(2)?.toString())
        }
    }

    /**
     * Executes a mutation script that returns the new version and applies [payload] to the local
     * view as this node's own event.
     *
     * [payload] defaults to [values] joined with the message delimiter, which is the event payload
     * of every script whose event carries exactly its arguments. A cancelled caller does not stop
     * the write.
     *
     * @return `true` if the script mutated Redis
     */
    protected suspend fun writeToRemoteAndApplyAwait(
        script: String,
        eventType: String,
        vararg values: String,
        payload: String = values.joinToString(msgDelimiterStr),
    ): Boolean {
        return runRemoteWrite {
            val version = executeScript<Long>(script, RScript.ReturnType.LONG, eventType, *values)
                .resyncOnScriptError(script)
                .awaitSingle()

            if (claimWriteVersion(newVersion = version, write = null)) {
                requestResync()
            }

            val isMutated = version > 0L

            if (isMutated) {
                applyOwnEvent(eventType, StreamEventData(version, instanceId, payload))
            }

            isMutated
        }
    }

    /**
     * Runs the `*Remote` write [block] to its end and counts it as in flight and as not yet applied
     * to the local view until [block] returned.
     *
     * Redis commits a sent script regardless of the caller, and only [block] applies it to the
     * local view, so [block] ignores the cancellation of the caller. The caller resumes once
     * Redisson received the answer or gave up on it and the dispatcher of the caller ran the rest
     * of [block]. A blocked dispatcher therefore delays the caller and every resync of this
     * structure.
     *
     * A [block] that throws, for example because the dispatcher rejected its resumption, may leave
     * a committed write unapplied and requests a resync.
     */
    private suspend fun <T> runRemoteWrite(block: suspend () -> T): T {
        return withContext(NonCancellable) {
            val result = pendingWrites.begin().use {
                remoteApplies.begin().use {
                    resyncOnFailure { block() }
                }
            }
            resyncIfOwnEventUnclaimed()

            result
        }
    }

    protected fun joinPayload(vararg parts: String): String = parts.joinToString(msgDelimiterStr)

    /**
     * Applies the event of a `*Remote` write of this node to the local view, and requests a resync
     * when the view may not hold the changes in the order in which Redis committed them.
     *
     * The tracker has passed [event] when an event that Redis committed later reached the view
     * first. An event of another node that is half applied, or applied meanwhile, may land on
     * either side of [event]. The tracker is read after [event] is applied, so an event that the
     * poll begins later lands after it.
     */
    private fun applyOwnEvent(eventType: String, event: StreamEventData) {
        val eventSeq = foreignEventSeq.get()

        try {
            onStreamEvent(eventType, event)
        } catch (t: Throwable) {
            log.atWarning()
                .withCause(t)
                .log("Error applying own remote mutation '$eventType' for '$id' ($streamKey)")
            requestResync()
        }

        if (!isForeignEventSettledSince(eventSeq) || versions.current > event.version) {
            requestResync()
        }
    }

    /**
     * Reads the remote snapshot and requests a resync when it is ahead of the locally applied
     * stream version.
     *
     * The local view is left unchanged: it may hold an own write that the snapshot predates.
     */
    protected fun readRemoteSnapshot(): Mono<R> {
        return loadRemoteSnapshot()
            .doOnNext { snapshot ->
                if (snapshot.version > versions.current) {
                    requestResync()
                }
            }
    }

    /**
     * Sends a batch mutation script and reconciles [write] with the versions Redis acknowledges,
     * with the same guarantees as [writeToRemote].
     */
    protected fun writeBatchToRemote(
        write: LocalWrite,
        script: String,
        eventType: String,
        vararg values: String,
    ) {
        prepareBatchWrite(write, script, eventType, *values).subscribe({}, {})
    }

    /**
     * Sends a batch mutation script like [writeBatchToRemote] and awaits its commit, with the same
     * guarantees as [writeToRemoteAwait].
     */
    protected suspend fun writeBatchToRemoteAwait(
        write: LocalWrite,
        script: String,
        eventType: String,
        vararg values: String,
    ) {
        prepareBatchWrite(write, script, eventType, *values)
            .runDetached()
            .awaitSingle()
    }

    /**
     * Batch counterpart of [prepareWrite].
     */
    private fun prepareBatchWrite(
        write: LocalWrite,
        script: String,
        eventType: String,
        vararg values: String,
    ): Mono<VersionRange> {
        val slot = pendingWrites.begin()

        return executeScript<List<Any>>(script, RScript.ReturnType.LIST, eventType, *values)
            .map { raw ->
                VersionRange(
                    first = raw.getOrNull(0).asLongOrZero(),
                    last = raw.getOrNull(1).asLongOrZero(),
                )
            }
            .doOnNext { range ->
                val isResyncNeeded = claimBatchVersions(range = range, write = write)
                finishWrite(slot = slot, isResyncNeeded = isResyncNeeded)
            }
            .resyncOnScriptError(script)
            .doFinally { slot.close() }
    }

    /**
     * Advances the tracker across [range] and claims its versions.
     *
     * @return `true` if the caller has to request a resync, on the same conditions as
     * [claimWriteVersion]
     */
    private fun claimBatchVersions(range: VersionRange, write: LocalWrite): Boolean {
        if (range.first == 0L && range.last == 0L) return write.hasChangedView

        val outcome = versions.applyRange(range.first, range.last)
        val isGap = outcome == StreamVersionTracker.Outcome.RESYNC

        for (version in range.first..range.last) {
            unclaimedOwnVersions.remove(version)
        }

        if (range.last <= 0L) return isGap

        wakeupBus.publish(streamKey, instanceId)

        return isGap || !write.isNextCommit(range.first)
    }

    protected fun readAtomicSnapshot(script: String): Mono<List<Any>> {
        return monoOf {
            scriptExecutor.execute(
                script,
                RScript.Mode.READ_WRITE,
                RScript.ReturnType.LIST,
                listOf(dataKey, versionKey),
            )
        }
    }

    private fun Any?.asLongOrZero(): Long {
        return when (this) {
            is Number -> toLong()
            null -> 0L
            else -> toString().toLongOrNull() ?: 0L
        }
    }

    protected fun applyVersion(ver: Long): Boolean {
        return when (versions.apply(ver)) {
            StreamVersionTracker.Outcome.APPLIED -> true
            StreamVersionTracker.Outcome.SKIPPED -> false
            StreamVersionTracker.Outcome.RESYNC -> {
                requestResync()
                false
            }
        }
    }

    private fun startPolling(): Job {
        return stream.pollContinuously(
            cursorId = cursorId,
            wakeups = wakeups,
            shouldPoll = { !resyncInFlight.get() },
        ) {
            onSuccess { batch ->
                for ((messageId, fields) in batch) {
                    if (resyncInFlight.get()) {
                        break
                    }

                    val type = fields[STREAM_FIELD_TYPE] ?: continue
                    val msg = fields[STREAM_FIELD_MSG] ?: continue

                    try {
                        processStreamEvent(type, msg)
                        cursorId.set(messageId)

                        if (resyncInFlight.get()) {
                            break
                        }
                    } catch (t: Throwable) {
                        log.atWarning()
                            .withCause(t)
                            .log("Error handling stream event for '$id' ($streamKey)")
                        requestResync()
                    }
                }
            }

            onFailure { e ->
                log.atWarning()
                    .withCause(e)
                    .log("Stream poll failed for '$id' ($streamKey)")
                requestResync()
            }
        }
    }

    /**
     * Requests a resync, which replaces the local view with a fresh snapshot once no own write is
     * in flight and no event of another node is half applied.
     *
     * A request that arrives while a resync runs makes it run once more afterwards, because the
     * running snapshot may predate the reason for the request. The snapshot that answers a request
     * is read after it and so covers every unclaimed event of this node.
     *
     * A request for a disposed structure does nothing.
     */
    protected fun requestResync() {
        if (isDisposed) return

        unclaimedOwnVersions.clear()
        resyncRequested.set(true)
        startRequestedResync()
    }

    private fun startRequestedResync() {
        while (resyncRequested.get() && resyncInFlight.compareAndSet(false, true)) {
            if (resyncRequested.getAndSet(false)) {
                runResync()

                return
            }

            resyncInFlight.set(false)
            wakeups.trySend(Unit)
        }
    }

    private fun runResync() {
        val subscription = Disposables.swap()
        resyncSubscription.set(subscription)

        val resync = loadFromRemote()
            .retryWhen(
                Retry.backoff(
                    Long.MAX_VALUE,
                    java.time.Duration.ofMillis(100),
                )
                    .maxBackoff(java.time.Duration.ofSeconds(5)),
            )
            .doFinally {
                resyncInFlight.set(false)

                if (!isDisposed) {
                    wakeups.trySend(Unit)
                    startRequestedResync()
                }
            }

        subscription.update(resync.subscribe())

        if (isDisposed) {
            subscription.dispose()
        }
    }

    /**
     * Reads and applies a snapshot while the structure is settled: no own write is in flight and
     * no event of another node is half applied.
     *
     * The first load of [init] and every resync apply their snapshot here, and the two may run at
     * the same time. A snapshot is discarded when either kind of activity, or the application of
     * another snapshot, overlapped its read. Activity that overlaps its application requests a
     * resync. The completion waits until a snapshot was applied; continuous own writes postpone it
     * indefinitely.
     *
     * Every snapshot after the first applied one notifies the listeners of its changes to the local
     * view, so the first load of the structure notifies nobody.
     */
    final override fun loadFromRemote(): Mono<Void> {
        return Mono.defer {
            val stamp = settleStamp()

            if (!isSettledSince(stamp)) {
                Mono.empty()
            } else {
                loadRemoteSnapshot()
                    .publishOn(RedisInstance.instance.listenerScheduler)
                    .filter { snapshot -> applyIfSettled(snapshot, stamp) }
            }
        }
            .repeatWhenEmpty { attempts ->
                attempts
                    .doOnNext(::warnOnLongSettleWait)
                    .delayElements(WRITES_SETTLE_DELAY.toJavaDuration())
            }
            .then()
    }

    /**
     * The activity of own writes and of foreign events, and the [StreamVersionTracker.epoch], at
     * one instant.
     */
    private class SettleStamp(val writes: Long, val foreignEvents: Long, val epoch: Long)

    private fun settleStamp(): SettleStamp {
        return SettleStamp(
            writes = pendingWrites.stamp(),
            foreignEvents = foreignEventSeq.get(),
            epoch = versions.epoch,
        )
    }

    /**
     * Returns whether no own write is in flight, no event of another node is half applied, and
     * neither began or ended since [stamp] was taken.
     */
    private fun isSettledSince(stamp: SettleStamp): Boolean {
        return pendingWrites.isQuietSince(stamp.writes) &&
            isForeignEventSettledSince(stamp.foreignEvents)
    }

    /**
     * Applies [snapshot] unless own writes or foreign events overlapped its read, or another
     * snapshot replaced the local view since [stamp] was taken.
     *
     * The monitor of [versions] makes the check and the application one step for concurrent loads.
     * The listeners run outside it, after the check for activity that overlapped the application,
     * so a write of a listener does not count as such.
     *
     * @return whether the snapshot was applied
     */
    private fun applyIfSettled(snapshot: R, stamp: SettleStamp): Boolean {
        val changes = synchronized(versions) {
            if (!isSettledSince(stamp) || versions.epoch != stamp.epoch) return false

            val isFirstSnapshot = !versions.isBootstrapped
            val changes = decodeAndOverride(snapshot)
            versions.bootstrap(snapshot.version)

            if (isFirstSnapshot) emptySequence() else changes
        }

        if (!isSettledSince(stamp)) {
            requestResync()
        }

        notifyResyncChanges(changes)

        return true
    }

    /**
     * Replaces the local view with [snapshot] like [overrideFromRemote].
     *
     * Reactor treats a [LinkageError], which a codec or serializer of an outdated plugin throws, as
     * fatal and would leave the load, and with it the connect, pending forever.
     *
     * @throws IllegalStateException if a codec or serializer throws a [LinkageError]
     */
    private fun decodeAndOverride(snapshot: R): Sequence<L> {
        try {
            return overrideFromRemote(snapshot)
        } catch (e: LinkageError) {
            throw IllegalStateException("Cannot decode the snapshot of '$id' ($dataKey).", e)
        }
    }

    /**
     * Notifies the listeners of [changes], which are computed while they are iterated.
     *
     * A failure to compute them is logged and not thrown: the view already holds the snapshot, so a
     * retried load could not report them again.
     */
    private fun notifyResyncChanges(changes: Sequence<L>) {
        try {
            for (change in changes) {
                notifyListeners(change)
            }
        } catch (t: Throwable) {
            log.atWarning()
                .withCause(t)
                .log("Error computing resync changes of '$id' ($streamKey), listeners miss them")
        }
    }

    private fun warnOnLongSettleWait(attempt: Long) {
        if (attempt != SETTLE_WARNING_ATTEMPT) return

        log.atWarning()
            .log(
                "Snapshot load of '%s' (%s) has waited %s for own writes and foreign events to " +
                    "settle; events of other nodes are not applied until it completes",
                id,
                streamKey,
                SETTLE_WARNING_WAIT,
            )
    }

    override fun dispose0() {
        resyncSubscription.getAndSet(null)?.dispose()

        try {
            runBlocking { wakeupBus.unregister(streamKey, wakeups) }
        } finally {
            super.dispose0()
        }
    }

    protected data class StreamEventData(
        val version: Long,
        val origin: String,
        private val encodedPayload: String,
    ) {
        fun payload(index: Int): String {
            require(index >= 0) { "Payload index must not be negative: $index" }

            var start = 0
            repeat(index) {
                val delimiter = encodedPayload.indexOf(MESSAGE_DELIMITER, start)
                if (delimiter < 0) throw IndexOutOfBoundsException(
                    "Missing stream payload at index $index",
                )
                start = delimiter + 1
            }
            val end = encodedPayload.indexOf(MESSAGE_DELIMITER, start)

            return if (end < 0) encodedPayload.substring(start) else encodedPayload.substring(
                start,
                end,
            )
        }

        fun payloadOrNull(index: Int): String? {
            return try {
                payload(index)
            } catch (_: IndexOutOfBoundsException) {
                null
            }
        }
    }

    protected data class VersionRange(
        val first: Long,
        val last: Long,
    )

    /**
     * Result of a direct remote mutation executed through [writeToRemoteWithPayloadAwait].
     *
     * [event] is the stream event the script appended, or `null` when nothing was written.
     * [extra] is the script-specific third result that is not part of the stream payload, if any.
     */
    protected class RemoteWriteResult(
        val event: StreamEventData?,
        val extra: String?,
    )
}
