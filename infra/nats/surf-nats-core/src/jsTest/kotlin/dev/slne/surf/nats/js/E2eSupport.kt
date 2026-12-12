package dev.slne.surf.nats.js

import dev.slne.surf.nats.js.api.ProtoMessage
import dev.slne.surf.nats.js.api.ProtoMessageInit
import dev.slne.surf.nats.js.codec.NatsHeaders
import dev.slne.surf.nats.js.codec.header
import dev.slne.surf.nats.js.external.nats.core.*
import dev.slne.surf.nats.js.external.nats.jetstream.*
import dev.slne.surf.nats.js.external.nats.obj.*
import dev.slne.surf.nats.js.external.protobuf.DescMessage
import dev.slne.surf.nats.js.external.protobuf.create
import dev.slne.surf.nats.js.external.protobuf.fromBinary
import dev.slne.surf.nats.js.external.protobuf.toBinary
import dev.slne.surf.nats.protocol.PayloadBucket
import dev.slne.surf.nats.protocol.ProtocolDefaults
import dev.slne.surf.nats.protocol.ProtocolHeaders
import dev.slne.surf.nats.protocol.ServiceNames
import js.typedarrays.Uint8Array
import kotlinx.coroutines.await
import node.crypto.randomUUID

/**
 * Raw nats.js helpers that play the JVM side of the protocol in the e2e tests.
 */
internal class RawNats(val connection: NatsConnection) {

    fun subscribe(subject: String, queue: String? = null, handler: (Msg) -> Unit): Subscription {
        val options = SubscriptionOptions(
            queue = queue,
            callback = { error, message ->
                if (error == null) handler(message)
            },
        )

        return connection.subscribe(subject, options)
    }

    suspend fun flush() = connection.flush().await()

    fun publish(subject: String, data: Uint8Array<*>, headers: MsgHdrs? = null) {
        connection.publish(subject, data, NatsPublishOptions(headers = headers))
    }

    fun encode(schema: DescMessage, init: ProtoMessageInit): Uint8Array<*> {
        return toBinary(schema, create(schema, init))
    }

    fun decode(schema: DescMessage, data: Uint8Array<*>): ProtoMessage = fromBinary(schema, data)

    /**
     * Headers of a JVM response or event: content type, origin and sender version.
     */
    fun jvmHeaders(origin: String = "jvm-responder@instance"): MsgHdrs {
        return protobufHeaders(
            ProtocolHeaders.ORIGIN to origin,
            ProtocolHeaders.SENDER_VERSION to "jvm",
        )
    }

    /**
     * Announces the JVM responder [origin] of [service] like the JVM `PresenceAnnouncer`: `join` at
     * once and `beat` for every `query`. Unsubscribe the result to stop answering queries.
     */
    fun announce(service: String, origin: String): Subscription {
        val subject = ServiceNames(service).presenceSubject
        val subscription = subscribe(subject) { message ->
            if (header(message, ProtocolHeaders.PRESENCE) == ProtocolHeaders.PRESENCE_QUERY) {
                presence(subject = subject, origin = origin, kind = ProtocolHeaders.PRESENCE_BEAT)
            }
        }
        presence(subject = subject, origin = origin, kind = ProtocolHeaders.PRESENCE_JOIN)

        return subscription
    }

    private fun presence(subject: String, origin: String, kind: String) {
        val headers = jvmHeaders(origin)
        headers.set(ProtocolHeaders.PRESENCE, kind)
        publish(subject, NatsHeaders.EMPTY_BODY, headers)
    }

    fun respond(request: Msg, data: Uint8Array<*>, headers: MsgHdrs = jvmHeaders()) {
        request.respond(data, NatsPublishOptions(headers = headers))
    }

    /**
     * Recreates the work-queue stream of [names] and its durable consumer with the JVM
     * `JetStreamProvisioner` settings; the DLQ stream is deleted.
     *
     * With [noAck] the stream stores and deduplicates publishes but never acknowledges them (lost
     * PubAcks).
     */
    suspend fun addPersistentStreams(names: ServiceNames, noAck: Boolean = false) {
        deletePersistentStreams(names)
        val manager = jetstreamManager(connection).await()
        manager.streams.add(
            StreamConfig(
                name = names.stream,
                subjects = arrayOf(names.streamFilter),
                retention = "workqueue",
                storage = "file",
                allow_msg_ttl = true,
                max_age = ProtocolDefaults.PERSIST_MAX_AGE_SECONDS * NANOS_PER_SECOND,
                duplicate_window = ProtocolDefaults.DEDUPE_WINDOW_SECONDS * NANOS_PER_SECOND,
                no_ack = noAck,
            ),
        ).await()
        manager.consumers.add(
            names.stream,
            ConsumerConfig(durable_name = names.durable, ack_policy = "explicit"),
        ).await()
    }

    /**
     * Deletes the work-queue stream and the DLQ stream of [names] when they exist.
     *
     * The tests of a persistent service share its streams, so each test starts by removing them.
     */
    suspend fun deletePersistentStreams(names: ServiceNames) {
        val streams = jetstreamManager(connection).await().streams

        for (stream in listOf(names.stream, names.dlqStream)) {
            try {
                streams.delete(stream).await()
            } catch (e: Throwable) {
                if (e.message?.contains("stream not found") != true) throw e
            }
        }
    }

    /**
     * Returns the next message of the durable consumer of [names], or `null` after [expiresMs].
     */
    suspend fun nextPersistent(names: ServiceNames, expiresMs: Int = 5000): JsMsg? {
        val consumer = jetstreamWithConsumers(connection).consumers.get(
            names.stream,
            names.durable,
        ).await()

        return consumer.next(NextOptions(expires = expiresMs)).await()
    }

    suspend fun streamMessages(stream: String): Int {
        return jetstreamManager(connection).await().streams.info(stream).await().state.messages
    }

    /**
     * Creates [bucket] like the JS `PayloadStore` when it does not exist yet.
     */
    suspend fun ensureBucket(bucket: PayloadBucket) {
        Objm(connection).create(
            bucket.bucketName,
            ObjectStoreOptions(
                ttl = bucket.ttl.inWholeNanoseconds.toDouble(),
                storage = "file",
                max_bytes = ProtocolDefaults.PAYLOAD_BUCKET_MAX_BYTES.toDouble(),
            ),
        ).await()
    }

    suspend fun bucketStatus(bucket: String): ObjectStoreStatus {
        return ObjmAdmin(connection).open(bucket).await().status().await()
    }

    suspend fun getBlob(bucket: String, name: String): Uint8Array<*>? {
        return Objm(connection).open(bucket).await().getBlob(name).await()
    }

    suspend fun putBlob(bucket: String, data: Uint8Array<*>): String {
        val name = randomUUID()
        val store = Objm(connection).open(bucket).await()
        store.putBlob(ObjectStoreMeta(name = name), data).await()

        return name
    }

    /**
     * Stores a link object that points to [targetName] in [bucket] and returns its name.
     */
    suspend fun putLink(bucket: String, targetName: String): String {
        val name = randomUUID()
        val store = ObjmAdmin(connection).open(bucket).await()
        val target = checkNotNull(store.info(targetName).await()) { "No object $targetName" }
        store.link(name, target).await()

        return name
    }

    suspend fun close() = connection.close().await()

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000.0
    }
}

internal fun header(message: Msg, name: String): String? = message.header(name)

internal fun header(message: JsMsg, name: String): String? {
    return message.headers?.get(name)?.takeIf { it.isNotEmpty() }
}

internal suspend fun rawNats(): RawNats = RawNats(TestNats.rawConnection())
