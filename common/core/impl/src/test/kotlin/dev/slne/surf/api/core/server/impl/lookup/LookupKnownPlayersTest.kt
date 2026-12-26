package dev.slne.surf.api.core.server.impl.lookup

import dev.slne.surf.api.core.command.KnownPlayers
import dev.slne.surf.api.core.server.impl.lookup.PlayerLookupServiceImplTest.FakeHttp
import dev.slne.surf.api.core.server.impl.lookup.PlayerLookupServiceImplTest.Reply
import dev.slne.surf.api.spring.SurfContexts
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.audience.Audience
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.util.*
import java.util.function.Supplier
import kotlin.test.*

class LookupKnownPlayersTest {

    private val uuid = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5")
    private val profile = Reply(200, """{"id":"069a79f444e94726a5befca90e38aaf5","name":"Notch"}""")
    private val http = FakeHttp { profile }
    private val service = PlayerLookupServiceImpl(http)
    private val players = LookupKnownPlayers(service)
    private val root = AnnotationConfigApplicationContext()

    @AfterTest
    fun close() {
        SurfContexts.uninstall()
        root.close()
        http.close()
    }

    @Test
    fun `a looked up name is cached in the spelling the API returned`() = runTest {
        service.lookupUuid("nOtCh")
        val requests = http.requests.size

        assertEquals(listOf("Notch"), players.cachedNames().toList())
        assertEquals(uuid, players.uuidOf("NOTCH"))
        assertEquals(requests, http.requests.size)
    }

    @Test
    fun `a looked up UUID caches its name`() = runTest {
        service.lookupUsername(uuid)

        assertEquals(listOf("Notch"), players.cachedNames().toList())
        assertEquals(uuid, players.uuidOf("notch"))
        assertTrue(players.isKnown(uuid))
        assertFalse(players.isKnown(UUID.randomUUID()))
    }

    @Test
    fun `an unknown player is not cached as a player`() = runTest {
        http.answer = { Reply(404) }
        service.lookupUuid("Nobody")

        assertEquals(emptyList(), players.cachedNames().toList())
        assertNull(players.uuidOf("Nobody"))
    }

    @Test
    fun `a running lookup is not waited for`() = runTest {
        val answer = CompletableDeferred<Reply>()
        http.answer = { answer.await() }
        val running = async(start = CoroutineStart.UNDISPATCHED) { service.lookupUuid("Notch") }

        assertEquals(emptyList(), players.cachedNames().toList())
        assertNull(players.uuidOf("Notch"))

        answer.complete(profile)
        running.await()
        assertEquals(uuid, players.uuidOf("Notch"))
    }

    @Test
    fun `it knows no online player`() {
        assertEquals(emptyList(), players.onlineNames(mockk<Audience>()).toList())
    }

    @Test
    fun `it serves a root without a platform bean`() {
        startRoot()

        assertIs<LookupKnownPlayers>(KnownPlayers.instance)
    }

    @Test
    fun `a platform bean takes its place`() {
        val platform = mockk<KnownPlayers>()
        root.beanFactory.registerSingleton("platform", platform)

        startRoot()

        assertSame(platform, KnownPlayers.instance)
    }

    private fun startRoot() {
        root.registerBean(PlayerLookupServiceImpl::class.java, Supplier { service })
        root.register(LookupKnownPlayers::class.java)
        root.refresh()
        SurfContexts.install(root)
    }
}
