package dev.slne.surf.api.core.server.impl.lookup

import dev.slne.surf.api.core.service.PlayerLookupResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.*
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerLookupServiceImplTest {

    internal class Reply(val status: Int, val body: String? = null)

    internal class FakeHttp(var answer: suspend (String) -> Reply) : JsonHttp() {
        val requests = ArrayList<String>()

        override suspend fun <T> get(
            url: String,
            deserializer: DeserializationStrategy<T>,
        ): Response<T> {
            requests += url
            val reply = answer(url)

            return Response(
                reply.status,
                reply.body?.let { Json.decodeFromString(deserializer, it) },
            )
        }
    }

    private val uuid = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5")
    private val profile = Reply(200, """{"id":"069a79f444e94726a5befca90e38aaf5","name":"Notch"}""")
    private val http = FakeHttp { profile }
    private val service = PlayerLookupServiceImpl(http)

    @AfterTest
    fun closeHttp() {
        http.close()
    }

    @Test
    fun `a known name is found`() = runTest {
        assertEquals(PlayerLookupResult.Found(uuid), service.lookupUuid("Notch"))
        assertEquals(uuid, service.getUuid("Notch"))
    }

    @Test
    fun `a known uuid is found`() = runTest {
        assertEquals(PlayerLookupResult.Found("Notch"), service.lookupUsername(uuid))
        assertEquals("Notch", service.getUsername(uuid))
    }

    @Test
    fun `a name Mojang does not know is not found and asks no other source`() = runTest {
        http.answer = { Reply(404) }

        assertEquals(PlayerLookupResult.NotFound, service.lookupUuid("NoSuchPlayer"))
        assertNull(service.getUuid("NoSuchPlayer"))
        assertEquals(1, http.requests.size)
    }

    @Test
    fun `a uuid Mojang does not know is not found`() = runTest {
        http.answer = { Reply(404) }

        assertEquals(PlayerLookupResult.NotFound, service.lookupUsername(uuid))
        assertNull(service.getUsername(uuid))
    }

    @Test
    fun `a rate-limited lookup is unavailable`() = runTest {
        http.answer = { Reply(429) }

        assertEquals(PlayerLookupResult.Unavailable, service.lookupUuid("Notch"))
        assertEquals(PlayerLookupResult.Unavailable, service.lookupUsername(uuid))
        assertNull(service.getUuid("Notch"))
        assertNull(service.getUsername(uuid))
    }

    @Test
    fun `a failing request is unavailable`() = runTest {
        http.answer = { throw IOException("connection reset") }

        assertEquals(PlayerLookupResult.Unavailable, service.lookupUuid("Notch"))
        assertEquals(PlayerLookupResult.Unavailable, service.lookupUsername(uuid))
    }

    @Test
    fun `a fallback source answers when Mojang fails`() = runTest {
        http.answer = { url ->
            if (url.startsWith("https://api.mojang.com")) Reply(503) else profile
        }

        assertEquals(PlayerLookupResult.Found(uuid), service.lookupUuid("Notch"))
    }

    @Test
    fun `an unavailable result is not cached as not found`() = runTest {
        http.answer = { Reply(500) }
        assertEquals(PlayerLookupResult.Unavailable, service.lookupUuid("Notch"))
        val failedRequests = http.requests.size

        http.answer = { profile }

        assertEquals(PlayerLookupResult.Found(uuid), service.lookupUuid("Notch"))
        assertEquals(failedRequests + 1, http.requests.size)
    }

    @Test
    fun `an unavailable username is not cached`() = runTest {
        http.answer = { Reply(500) }
        assertEquals(PlayerLookupResult.Unavailable, service.lookupUsername(uuid))

        http.answer = { profile }

        assertEquals(PlayerLookupResult.Found("Notch"), service.lookupUsername(uuid))
    }

    @Test
    fun `a found player is cached`() = runTest {
        service.lookupUuid("Notch")
        val requests = http.requests.size

        assertEquals(PlayerLookupResult.Found(uuid), service.lookupUuid("Notch"))
        assertEquals(requests, http.requests.size)
    }

    @Test
    fun `an unknown player is cached`() = runTest {
        http.answer = { Reply(404) }
        service.lookupUuid("NoSuchPlayer")

        http.answer = { profile }

        assertEquals(PlayerLookupResult.NotFound, service.lookupUuid("NoSuchPlayer"))
        assertEquals(1, http.requests.size)
    }
}
