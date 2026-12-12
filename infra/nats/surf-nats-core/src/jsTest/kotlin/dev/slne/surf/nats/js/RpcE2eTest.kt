package dev.slne.surf.nats.js

import dev.slne.surf.nats.js.api.MethodSchema
import dev.slne.surf.nats.js.codec.NatsHeaders
import dev.slne.surf.nats.js.error.NatsCallTimeoutError
import dev.slne.surf.nats.js.error.NatsNoRespondersError
import dev.slne.surf.nats.js.error.NatsRemoteError
import dev.slne.surf.nats.js.external.nats.core.Msg
import dev.slne.surf.nats.js.external.protobuf.DescMethod
import dev.slne.surf.nats.js.external.protobuf.DescService
import dev.slne.surf.nats.js.fixtures.*
import dev.slne.surf.nats.protocol.ProtocolHeaders
import dev.slne.surf.nats.runtime.epochMillis
import js.objects.unsafeJso
import kotlinx.coroutines.await
import kotlinx.coroutines.delay
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds

class RpcE2eTest {

    private fun method(service: DescService, name: String): DescMethod {
        return service.methods.first { it.localName == name }
    }

    private fun findRequest(name: String? = null): FindPlayerRequest {
        return unsafeJso { if (name != null) this.name = name }
    }

    private val service = "surf.natsjs.test.v1.PlayerService"

    private val presenceWarmup = 1_300.milliseconds

    private fun subject(method: String) = "surf.rpc.$service.$method"

    private fun RawNats.answerUnknown(origin: String) {
        subscribe(subject("Locate")) { message ->
            val headers = jvmHeaders(origin)
            headers.set(ProtocolHeaders.ANSWER, ProtocolHeaders.ANSWER_UNKNOWN)
            respond(message, NatsHeaders.EMPTY_BODY, headers)
        }
    }

    @Test
    fun coreCallSendsTheProtocolHeadersAndDecodesTheResponse() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            val requests = mutableListOf<Msg>()
            raw.subscribe(subject("FindPlayer"), queue = service) { request ->
                requests += request
                val name = raw.decode(
                    FindPlayerRequestSchema,
                    request.data,
                ).fields<FindPlayerRequest>().name
                raw.respond(
                    request,
                    raw.encode(
                        FindPlayerResponseSchema,
                        unsafeJso<FindPlayerResponse> {
                            this.name = name
                            server = "lobby"
                        },
                    ),
                )
            }
            raw.flush()

            val before = epochMillis()
            val response = client.call(method(PlayerService, "findPlayer"), findRequest("Steve"))
                .await()
                .fields<FindPlayerResponse>()
            assertEquals("Steve", response.name)
            assertEquals("lobby", response.server)

            val request = requests.single()
            assertEquals(
                ProtocolHeaders.PROTOBUF_CONTENT_TYPE,
                header(request, ProtocolHeaders.CONTENT_TYPE),
            )
            assertEquals(client.origin, header(request, ProtocolHeaders.ORIGIN))
            val deadline = header(request, ProtocolHeaders.DEADLINE)!!.toLong()
            assertTrue(
                deadline >= before + 4_000 && deadline <= epochMillis() + 5_000,
                "deadline $deadline",
            )
            assertNull(header(request, ProtocolHeaders.PAYLOAD_REF))
        } finally {
            client.close().await()
            raw.close()
        }
    }

    @Test
    fun surfErrorBecomesNatsRemoteErrorAndEmptyResponsesAreUnit() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            raw.subscribe(subject("FindPlayer"), queue = service) { request ->
                val headers = raw.jvmHeaders()
                headers.set(ProtocolHeaders.ERROR, "java.lang.IllegalStateException")
                raw.respond(request, utf8Bytes("player is offline"), headers)
            }
            raw.subscribe(subject("Kick"), queue = service) { request ->
                raw.respond(
                    request,
                    NatsHeaders.EMPTY_BODY,
                )
            }
            raw.flush()

            val error = assertFails {
                client.call(method(PlayerService, "findPlayer"), findRequest("x")).await()
            }
            val remote = assertIs<NatsRemoteError>(error)
            assertEquals("java.lang.IllegalStateException", remote.type)
            assertEquals("player is offline", remote.remoteMessage)

            val kicked = client.call(method(PlayerService, "kick"), findRequest("x")).await()
            assertEquals("undefined", jsTypeOf(kicked))
        } finally {
            client.close().await()
            raw.close()
        }
    }

    @Test
    fun noRespondersAndTimeout() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            val noResponders = assertFails {
                client.call(method(PlayerService, "findPlayer"), findRequest("x")).await()
            }
            assertEquals(
                subject("FindPlayer"),
                assertIs<NatsNoRespondersError>(noResponders).subject,
            )

            raw.subscribe(subject("FindPlayer"), queue = service) { }
            raw.flush()
            val started = epochMillis()
            val timeout = assertFails {
                client.call(
                    method(PlayerService, "findPlayer"),
                    findRequest("x"),
                    callOptions(300),
                ).await()
            }
            val timeoutError = assertIs<NatsCallTimeoutError>(timeout)
            assertEquals(300, timeoutError.timeoutMs)
            assertEquals(subject("FindPlayer"), timeoutError.subject)
            assertTrue(epochMillis() - started < 3_000)

            // The contract timeout (call_timeout_seconds: 1) applies without an option.
            raw.subscribe(subject("SlowFind"), queue = service) { }
            raw.flush()
            val contractTimeout = assertFails {
                client.call(method(PlayerService, "slowFind"), findRequest("x")).await()
            }
            assertEquals(1000, assertIs<NatsCallTimeoutError>(contractTimeout).timeoutMs)
        } finally {
            client.close().await()
            raw.close()
        }
    }

    @Test
    fun callValidatesTheRequestAndTheMethodKind() = e2eTest {
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            val missing = assertFails {
                client.call(method(PlayerService, "findPlayer"), findRequest()).await()
            }
            assertTrue(missing.message!!.contains("'name'"), missing.message)

            val answerMethod = assertFails {
                client.call(method(PlayerService, "locate"), findRequest("x")).await()
            }
            assertTrue(answerMethod.message!!.contains("use callAnswer"), answerMethod.message)

            val valueMethod = assertFails {
                client.callAnswer(method(PlayerService, "findPlayer"), findRequest("x")).await()
            }
            assertTrue(valueMethod.message!!.contains("use call"), valueMethod.message)

            assertFailsWith<IllegalArgumentException> {
                client.call(
                    FindPlayerRequestSchema.unsafeCast<MethodSchema>(),
                    findRequest(),
                ).await()
            }
        } finally {
            client.close().await()
        }
    }

    @Test
    fun anyInstanceCallReachesOneMemberOfTheServiceQueueGroup() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            val registry = "surf.natsjs.test.v1.RegistryService"
            val served = mutableListOf<String>()

            for (responder in listOf("first", "second")) {
                raw.subscribe("surf.rpc.$registry.Lookup", queue = registry) { request ->
                    served += responder
                    raw.respond(
                        request,
                        raw.encode(
                            FindPlayerResponseSchema,
                            unsafeJso<FindPlayerResponse> { name = responder },
                        ),
                    )
                }
            }

            raw.flush()
            val response = client.call(method(RegistryService, "lookup"), findRequest("x")).await()
            assertEquals(served.single(), response.fields<FindPlayerResponse>().name)
        } finally {
            client.close().await()
            raw.close()
        }
    }

    @Test
    fun allInstancesFirstKnownAnswerWins() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            val locate = subject("Locate")
            repeat(2) {
                raw.subscribe(locate) { request ->
                    val headers = raw.jvmHeaders()
                    headers.set(ProtocolHeaders.ANSWER, ProtocolHeaders.ANSWER_UNKNOWN)
                    raw.respond(request, NatsHeaders.EMPTY_BODY, headers)
                }
            }
            raw.subscribe(locate) { request ->
                raw.respond(
                    request,
                    raw.encode(
                        LocateResponseSchema,
                        unsafeJso<LocateResponse> { server = "lobby-2" },
                    ),
                )
            }
            raw.flush()

            val started = epochMillis()
            val answer = client.callAnswer(
                method(PlayerService, "locate"),
                findRequest("Steve"),
                callOptions(5_000),
            ).await()
            assertEquals(true, answer.known)
            assertEquals("lobby-2", answer.value.fields<LocateResponse>().server)
            assertTrue(epochMillis() - started < 4_000, "the first known answer ends the call")
        } finally {
            client.close().await()
            raw.close()
        }
    }

    @Test
    fun allInstancesNoRespondersIsACompleteNegative() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            val started = epochMillis()
            val none = client.callAnswer(
                method(PlayerService, "locate"),
                findRequest("Steve"),
                callOptions(5_000),
            ).await()

            assertEquals(false, none.known)
            assertTrue(epochMillis() - started < 4_000, "no responders ends the call")
        } finally {
            client.close().await()
            raw.close()
        }
    }

    @Test
    fun allInstancesEveryLiveInstanceUnknownEndsBeforeTheTimeout() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            val locate = method(PlayerService, "locate")
            val request = findRequest("Steve")
            for (origin in listOf("lobby-1@a", "lobby-2@b")) {
                raw.announce(service = service, origin = origin)
                raw.answerUnknown(origin)
            }
            raw.flush()

            // The first call starts the presence tracker, which ends no call early in its warm-up
            assertFailsWith<NatsCallTimeoutError> {
                client.callAnswer(locate, request, callOptions(300)).await()
            }
            delay(presenceWarmup)

            val started = epochMillis()
            val answer = client.callAnswer(locate, request, callOptions(5_000)).await()
            assertEquals(false, answer.known)
            assertTrue(epochMillis() - started < 3_000, "every live instance answered")
        } finally {
            client.close().await()
            raw.close()
        }
    }

    @Test
    fun allInstancesSilentLiveInstanceThrowsNatsCallTimeoutError() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            val locate = method(PlayerService, "locate")
            val request = findRequest("Steve")
            raw.announce(service = service, origin = "lobby-1@a")
            raw.answerUnknown("lobby-1@a")
            raw.announce(service = service, origin = "lobby-2@b")
            raw.flush()

            assertFailsWith<NatsCallTimeoutError> {
                client.callAnswer(locate, request, callOptions(300)).await()
            }
            delay(presenceWarmup)

            val started = epochMillis()
            val error = assertFailsWith<NatsCallTimeoutError> {
                client.callAnswer(locate, request, callOptions(1_000)).await()
            }
            assertEquals(subject("Locate"), error.subject)
            assertEquals(1_000, error.timeoutMs)
            assertTrue(epochMillis() - started >= 900, "the silent instance holds the call back")
        } finally {
            client.close().await()
            raw.close()
        }
    }

    @Test
    fun allInstancesErrorWithoutKnownAnswerIsThrownAtTheTimeout() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            raw.answerUnknown("lobby-1@a")
            raw.subscribe(subject("Locate")) { message ->
                val headers = raw.jvmHeaders()
                headers.set(ProtocolHeaders.ERROR, "java.lang.RuntimeException")
                raw.respond(message, utf8Bytes("broken"), headers)
            }
            raw.flush()

            val error = assertFails {
                client.callAnswer(
                    method(PlayerService, "locate"),
                    findRequest("Steve"),
                    callOptions(400),
                ).await()
            }
            assertEquals("java.lang.RuntimeException", assertIs<NatsRemoteError>(error).type)
        } finally {
            client.close().await()
            raw.close()
        }
    }

    @Test
    fun allInstancesWithoutResultFansOut() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            val received = mutableListOf<Msg>()
            repeat(2) { raw.subscribe(subject("Broadcast")) { received += it } }
            raw.flush()

            val result = client.call(method(PlayerService, "broadcast"), findRequest("all")).await()
            assertEquals("undefined", jsTypeOf(result))

            eventually { received.size == 2 }
            delay(100.milliseconds)
            assertEquals(2, received.size)
            assertTrue(
                received.all { it.reply == null || it.reply == "" },
                "fan-out has no reply subject",
            )
            assertTrue(received.all { header(it, ProtocolHeaders.DEADLINE) != null })
            assertEquals(
                "all",
                raw.decode(
                    FindPlayerRequestSchema,
                    received.first().data,
                ).fields<FindPlayerRequest>().name,
            )
        } finally {
            client.close().await()
            raw.close()
        }
    }

    @Test
    fun allInstancesUndecodableAnswersAreRecorded() = e2eTest {
        val raw = rawNats()
        val client = TestNats.client(uniqueName("rpc-caller"))

        try {
            val locate = method(PlayerService, "locate")
            val request = findRequest("Steve")
            raw.subscribe(subject("Locate")) { message ->
                raw.respond(
                    message,
                    bytes(0x0a, 0x7f),
                    raw.jvmHeaders(),
                )
            }
            raw.flush()

            // Only undecodable answers: the decoding error is thrown when the call ends
            val error = assertFails { client.callAnswer(locate, request, callOptions(400)).await() }
            assertTrue(error !is NatsRemoteError, "unexpected $error")

            // A known answer of another responder still wins
            raw.subscribe(subject("Locate")) { message ->
                raw.respond(
                    message,
                    raw.encode(
                        LocateResponseSchema,
                        unsafeJso<LocateResponse> { server = "lobby-3" },
                    ),
                )
            }
            raw.flush()
            val answer = client.callAnswer(locate, request, callOptions(5_000)).await()
            assertEquals(true, answer.known)
            assertEquals("lobby-3", answer.value.fields<LocateResponse>().server)
        } finally {
            client.close().await()
            raw.close()
        }
    }
}
