package dev.slne.surf.nats.js.rpc

import dev.slne.surf.nats.descriptor.NatsResultKind
import dev.slne.surf.nats.js.api.Answer
import dev.slne.surf.nats.js.api.CallOptions
import dev.slne.surf.nats.js.api.ProtoMessage
import dev.slne.surf.nats.js.api.ProtoMessageInit
import dev.slne.surf.nats.js.client.JsRuntimeDefaults
import dev.slne.surf.nats.js.client.NatsClientImpl
import dev.slne.surf.nats.js.codec.decodeToString
import dev.slne.surf.nats.js.codec.header
import dev.slne.surf.nats.js.codec.statusCode
import dev.slne.surf.nats.js.error.NatsCallTimeoutError
import dev.slne.surf.nats.js.error.NatsRemoteError
import dev.slne.surf.nats.js.error.NatsRpcError
import dev.slne.surf.nats.js.external.nats.core.*
import dev.slne.surf.nats.js.external.nats.jetstream.JetStreamPublishOptions
import dev.slne.surf.nats.js.external.nats.jetstream.StreamExpectations
import dev.slne.surf.nats.js.interop.positiveTimeoutOrNull
import dev.slne.surf.nats.protocol.PayloadBucket
import dev.slne.surf.nats.protocol.ProtocolDefaults
import dev.slne.surf.nats.protocol.ProtocolHeaders
import dev.slne.surf.nats.rpc.Recipients
import dev.slne.surf.nats.runtime.RuntimeDefaults
import dev.slne.surf.nats.runtime.headerLineBytes
import dev.slne.surf.nats.runtime.randomId
import dev.slne.surf.nats.runtime.rpc.*
import js.typedarrays.Uint8Array
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration

/**
 * Client side of the surf-nats RPC protocol, following the JVM `RpcCallerImpl` flow by flow.
 */
internal class RpcCaller(private val client: NatsClientImpl) {
    private val connection get() = client.connection
    private val payloads get() = client.payloads
    private val presenceTrackers = HashMap<String, PresenceTracker>()

    /**
     * Returns `undefined` for UNIT methods, the decoded response for VALUE methods and an [Answer]
     * for ANSWER methods.
     */
    suspend fun call(
        method: MethodDescriptor,
        request: ProtoMessageInit?,
        options: CallOptions?,
    ): Any? {
        val timeout = positiveTimeoutOrNull(options?.timeoutMs, "Call timeout") ?: method.timeout

        val flow = method.flow
        if (flow != CallFlow.CORE) return callPersistent(
            method,
            flow,
            request,
            timeout,
            options?.idempotencyKey,
        )

        val headers = client.headers()
        val encoded = method.encodeRequest(request)
        val body = payloads.offload(
            headers,
            encoded,
            timeout,
            flow.bucket,
            stampDeadline = flow.sendsDeadline,
        )

        return when (method.recipients) {
            Recipients.ANY_INSTANCE -> callOne(method, headers, body, timeout)
            Recipients.ALL_INSTANCES -> callAll(method, headers, body, timeout)
        }
    }

    private suspend fun callOne(
        method: MethodDescriptor,
        headers: MsgHdrs,
        body: Uint8Array<*>,
        timeout: Duration,
    ): Any? {
        val subject = method.subject
        val timeoutMs = timeout.inWholeMilliseconds.toInt()
        val reply = try {
            connection.request(
                subject,
                body,
                RequestOptions(timeout = timeoutMs, headers = headers),
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw mapRequestError(e, subject, timeoutMs)
        }

        return decodeReply(method, reply)
    }

    /**
     * Publishes a fan-out without a reply subject for UNIT methods. For ANSWER methods, collects
     * the replies on an inbox until the first decodable known answer, a no-responders status, a
     * reply of every live instance or [timeout]. Without a known answer the first recorded failure
     * is thrown. At the timeout, the answer is unknown only if the presence warm-up has ended and
     * at least one live instance is known, all of which have answered. Otherwise
     * [NatsCallTimeoutError] is thrown.
     */
    private suspend fun callAll(
        method: MethodDescriptor,
        headers: MsgHdrs,
        body: Uint8Array<*>,
        timeout: Duration,
    ): Any? {
        val subject = method.subject

        if (method.result == NatsResultKind.UNIT) {
            connection.publish(subject, body, NatsPublishOptions(headers = headers))

            return undefined
        }

        val presence = presenceOf(method)
        val inbox = createInbox()
        val replies = Channel<Msg>(Channel.UNLIMITED)
        val subscription = connection.subscribe(
            inbox,
            SubscriptionOptions(
                callback = { error, reply ->
                    if (error == null) replies.trySend(reply) else replies.close(error)
                },
            ),
        )

        try {
            connection.publish(subject, body, NatsPublishOptions(reply = inbox, headers = headers))

            val call = AllCall(presence)

            return withTimeoutOrNull(timeout) {
                collect(method, replies, call)
            } ?: call.endAtTimeout(subject, timeout)
        } finally {
            subscription.unsubscribe()
            replies.close()
        }
    }

    private suspend fun collect(
        method: MethodDescriptor,
        replies: ReceiveChannel<Msg>,
        call: AllCall,
    ): Answer {
        for (reply in replies) {
            val kind = classifyAllReply(
                reply.statusCode(),
                reply.header(ProtocolHeaders.ERROR),
                reply.header(ProtocolHeaders.ANSWER),
            )

            when (kind) {
                AllReply.NO_RESPONDERS -> return call.noAnswer()
                AllReply.OTHER_STATUS -> continue
                AllReply.UNKNOWN -> call.answeredBy(reply.header(ProtocolHeaders.ORIGIN))
                AllReply.REMOTE_ERROR -> {
                    val origin = reply.header(ProtocolHeaders.ORIGIN)
                    call.answeredBy(origin)
                    val remoteType = reply.header(ProtocolHeaders.ERROR)!!
                    call.record(NatsRemoteError(remoteType, reply.data.decodeToString()))
                    client.logger.warn(
                        "ALL_INSTANCES responder $origin failed on ${method.subject}: $remoteType",
                    )
                }

                AllReply.ANSWER -> {
                    val origin = reply.header(ProtocolHeaders.ORIGIN)
                    call.answeredBy(origin)
                    val decoded = try {
                        decodeBody(method, reply)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        call.record(e)
                        client.logger.warn(
                            "Undecodable ALL_INSTANCES answer from $origin on ${method.subject}",
                            e,
                        )
                        null
                    }
                    if (decoded != null) return Answer(known = true, value = decoded)
                }
            }

            if (call.hasEveryoneAnswered()) return call.noAnswer()
        }

        error("reply channel closed")
    }

    private fun presenceOf(method: MethodDescriptor): PresenceTracker {
        val subject = method.service.names.presenceSubject

        return presenceTrackers.getOrPut(subject) {
            PresenceTracker(client, subject).also { tracker -> tracker.start() }
        }
    }

    private suspend fun decodeReply(method: MethodDescriptor, reply: Msg): Any? {
        reply.header(ProtocolHeaders.ERROR)?.let { remoteType ->
            throw NatsRemoteError(remoteType, reply.data.decodeToString())
        }

        return when (method.result) {
            NatsResultKind.UNIT -> undefined
            NatsResultKind.VALUE -> decodeBody(method, reply)
            NatsResultKind.ANSWER -> error(
                "ANSWER replies of ${method.label} are collected by callAll",
            )
        }
    }

    private suspend fun decodeBody(method: MethodDescriptor, reply: Msg): ProtoMessage {
        return method.decodeResponse(
            payloads.resolve(reply, PayloadBucket.TRANSIENT, delete = true),
            reply.header(ProtocolHeaders.CONTENT_TYPE),
            "reply on ${reply.subject}",
        )
    }

    /**
     * Publishes a FIRE or PERSISTENT_RPC request to the method's stream.
     *
     * A FIRE ends with the PubAck, and its [timeout] must fit into the duplicate window. A
     * PERSISTENT_RPC subscribes to its `Surf-Reply-To` inbox before publishing, republishes for at
     * most the duplicate window and waits for one reply until [timeout].
     */
    private suspend fun callPersistent(
        method: MethodDescriptor,
        flow: CallFlow,
        request: ProtoMessageInit?,
        timeout: Duration,
        idempotencyKey: String?,
    ): Any? {
        val subject = method.subject
        val stream = method.stream

        if (flow == CallFlow.FIRE) {
            PersistentRules.requireFireTimeout(timeout, RuntimeDefaults.dedupeWindow, method.label)
        }

        if (idempotencyKey != null) {
            ProtocolHeaders.idempotencyKeyProblem(idempotencyKey)?.let {
                throw IllegalArgumentException(
                    it,
                )
            }
        }

        val headers = client.headers()
        // The responder's message identity. Nats-Msg-Id stays unique per call, so JetStream stores
        // a repeat again
        if (idempotencyKey != null) {
            headers.set(ProtocolHeaders.MESSAGE_ID, idempotencyKey)
        }

        val encoded = method.encodeRequest(request)

        val inbox = if (flow.sendsReplyTo) createInbox() else null

        if (inbox != null) {
            headers.set(ProtocolHeaders.REPLY_TO, inbox)
        }

        headers.set(ProtocolHeaders.NATS_MSG_ID, randomId())

        if (flow.sendsTtl) {
            headers.set(
                ProtocolHeaders.NATS_TTL,
                "${ProtocolDefaults.natsTtlSeconds(timeout)}s",
            )
        }

        val body = payloads.offload(
            headers,
            encoded,
            flow.offloadLifetime(timeout),
            flow.bucket,
            // nats.js adds the expected stream header for the publish options after the offload
            // check
            extraHeaderBytes = headerLineBytes(ProtocolHeaders.NATS_EXPECTED_STREAM, stream),
            stampDeadline = flow.sendsDeadline,
        )
        val options = publishOptions(headers, stream)

        if (inbox == null) {
            try {
                withTimeout(timeout) {
                    publishPersistent(subject, body, options)
                }
            } catch (_: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                throw NatsCallTimeoutError(subject, timeout.inWholeMilliseconds.toInt())
            }

            return undefined
        }

        val reply = CompletableDeferred<Msg>()
        val subscription = connection.subscribe(
            inbox,
            SubscriptionOptions(
                max = 1,
                callback = { error, received ->
                    if (error == null) reply.complete(received) else reply.completeExceptionally(
                        error,
                    )
                },
            ),
        )

        try {
            val response = withTimeoutOrNull(timeout) {
                withTimeoutOrNull(
                    PersistentRules.publishPhase(
                        timeout,
                        RuntimeDefaults.dedupeWindow,
                    ),
                ) {
                    publishPersistent(subject, body, options)
                } ?: return@withTimeoutOrNull null
                reply.await()
            } ?: throw NatsCallTimeoutError(subject, timeout.inWholeMilliseconds.toInt())

            return decodeReply(method, response)
        } finally {
            subscription.unsubscribe()
        }
    }

    private fun publishOptions(headers: MsgHdrs, stream: String): JetStreamPublishOptions {
        return JetStreamPublishOptions(
            headers = headers,
            expect = StreamExpectations(streamName = stream),
            timeout = JsRuntimeDefaults.jetStreamPublishTimeout?.inWholeMilliseconds?.toInt(),
        )
    }

    /**
     * Publishes until a PubAck arrives, repeating timed-out attempts with the same `Nats-Msg-Id` so
     * the stream deduplicates them. A rejection becomes [NatsRpcError].
     */
    private suspend fun publishPersistent(
        subject: String,
        body: Uint8Array<*>,
        options: JetStreamPublishOptions,
    ) {
        while (true) {
            try {
                client.jetStream.publish(subject, body, options).await()

                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (!isTimeout(e)) throw NatsRpcError(
                    "JetStream publish on $subject failed: ${e.message}",
                    e,
                )
                currentCoroutineContext().ensureActive()
            }
        }
    }

    /**
     * The state of one `ALL_INSTANCES` call: the origins that have answered and the failures.
     */
    private class AllCall(private val presence: PresenceTracker) : FailureRecorder() {
        private val answered = HashSet<String>()

        fun answeredBy(origin: String?) {
            if (origin == null) return

            answered.add(origin)
            presence.seen(origin)
        }

        fun hasEveryoneAnswered(): Boolean = presence.allAnswered(answered)

        fun noAnswer(): Answer {
            throwIfAny()

            return Answer(known = false)
        }

        fun endAtTimeout(subject: String, timeout: Duration): Answer {
            if (hasEveryoneAnswered()) return noAnswer()

            throwIfAny()

            throw NatsCallTimeoutError(subject, timeout.inWholeMilliseconds.toInt())
        }
    }
}
