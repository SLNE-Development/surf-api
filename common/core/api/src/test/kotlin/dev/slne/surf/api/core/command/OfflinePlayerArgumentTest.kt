package dev.slne.surf.api.core.command

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.ArgumentContext
import dev.slne.surf.api.command.SuggestionContext
import dev.slne.surf.api.core.service.PlayerLookupResult
import dev.slne.surf.api.core.service.PlayerLookupService
import dev.slne.surf.api.messages.adventure.plain
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.TranslatableComponent
import java.util.*
import kotlin.test.*

class OfflinePlayerArgumentTest {

    private val lookup = mockk<PlayerLookupService>()
    private val players = mockk<KnownPlayers> {
        every { uuidOf(any()) } returns null
        every { isKnown(any()) } returns false
    }
    private val argument = offlinePlayer(lookup = { lookup }, knownPlayers = { players })

    @Test
    fun `offlinePlayer reads the UUID of a name that only the lookup knows`() = runTest {
        val uuid = UUID.randomUUID()
        coEvery { lookup.lookupUuid("Notch") } returns PlayerLookupResult.Found(uuid)

        assertTrue(argument.isSuspending)
        assertEquals(uuid, read("Notch"))
    }

    @Test
    fun `a known player is read without a lookup`() = runTest {
        val uuid = UUID.randomUUID()
        every { players.uuidOf("nOtCh") } returns uuid

        assertEquals(uuid, read("nOtCh"))
        coVerify(exactly = 0) { lookup.lookupUuid(any()) }
    }

    @Test
    fun `the dashed UUID of a known player is read without a lookup`() = runTest {
        val uuid = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5")
        every { players.isKnown(uuid) } returns true

        assertEquals(uuid, read("069a79f4-44e9-4726-a5be-fca90e38aaf5"))
        assertEquals(uuid, read("069A79F4-44E9-4726-A5BE-FCA90E38AAF5"))

        coVerify(exactly = 0) { lookup.lookupUsername(any()) }
    }

    @Test
    fun `any other UUID has to belong to a player`() = runTest {
        val player = UUID.randomUUID()
        val nobody = UUID.randomUUID()
        val unanswered = UUID.randomUUID()
        coEvery { lookup.lookupUsername(player) } returns PlayerLookupResult.Found("Notch")
        coEvery { lookup.lookupUsername(nobody) } returns PlayerLookupResult.NotFound
        coEvery { lookup.lookupUsername(unanswered) } returns PlayerLookupResult.Unavailable

        assertEquals(player, read("$player"))
        assertEquals("argument.player.unknown()", failureFor("$nobody"))
        assertEquals("commands.fetchprofile.id.failure($unanswered)", failureFor("$unanswered"))
    }

    @Test
    fun `a UUID in another form is no player`() = runTest {
        for (text in listOf("069a79f444e94726a5befca90e38aaf5", "1-2-3-4-5")) {
            assertEquals("argument.player.unknown()", failureFor(text), text)
        }
    }

    @Test
    fun `an unknown player and an unavailable lookup fail with their own message`() = runTest {
        coEvery { lookup.lookupUuid("nobody") } returns PlayerLookupResult.NotFound
        coEvery { lookup.lookupUuid("someone") } returns PlayerLookupResult.Unavailable

        assertEquals("argument.player.unknown()", failureFor("nobody"))
        assertEquals("commands.fetchprofile.name.failure(someone)", failureFor("someone"))
    }

    @Test
    fun `a text that is no player name is unknown without a lookup`() = runTest {
        for (name in listOf("", "a".repeat(17), "with.dot", "with-dash")) {
            assertEquals("argument.player.unknown()", failureFor(name), name)
        }

        coVerify(exactly = 0) { lookup.lookupUuid(any()) }
    }

    @Test
    fun `names of one and of sixteen characters are looked up`() = runTest {
        val uuid = UUID.randomUUID()
        coEvery { lookup.lookupUuid(any()) } returns PlayerLookupResult.Found(uuid)

        assertEquals(uuid, read("a"))
        assertEquals(uuid, read("Sixteen_Chars_16"))
    }

    @Test
    fun `online names are suggested before cached names, each once`() = runTest {
        val viewer = mockk<Audience>()
        every { players.onlineNames(viewer) } returns listOf("Zoe", "Alex")
        every { players.cachedNames() } returns listOf("alex", "Steve", "Bob", "steve", "ZOE")

        assertEquals(listOf("Zoe", "Alex", "Steve", "Bob"), suggestionsFor("", viewer))
    }

    @Test
    fun `only names that start with the typed text are suggested`() = runTest {
        every { players.onlineNames(any()) } returns listOf("Steve", "Alex")
        every { players.cachedNames() } returns listOf("stan", "Bob")

        assertEquals(listOf("Steve", "stan"), suggestionsFor("ST"))
    }

    @Test
    fun `at most a hundred cached names that match are suggested`() = runTest {
        val online = List(120) { index -> "online$index" }
        val cached = List(150) { index -> "other$index" } + List(150) { index -> "cached$index" }
        every { players.onlineNames(any()) } returns online
        every { players.cachedNames() } returns cached

        assertEquals(online, suggestionsFor("on"))
        assertEquals(List(100) { index -> "cached$index" }, suggestionsFor("cached"))
        assertEquals(220, suggestionsFor("").size)
    }

    @Test
    fun `offlinePlayer uses a Brigadier type`() {
        val type = argument.syntax.createType()

        assertEquals("com.mojang.brigadier.arguments", type.javaClass.packageName)
        assertEquals("brigadier:string", argument.syntax.key)
    }

    private suspend fun suggestionsFor(
        typed: String,
        viewer: Audience = mockk<Audience>(),
    ): List<String> {
        val suggested = ArrayList<String>()
        val context = mockk<SuggestionContext<Audience>> {
            every { input } returns typed
            every { sender } returns viewer
            every { suggest(any(), any(), any()) } answers { suggested.add(firstArg()) }
        }

        for (provider in argument.suggestions.providers) {
            provider(context)
        }

        return suggested
    }

    private suspend fun read(name: String): UUID {
        val parsed: Any = checkNotNull(argument.syntax.createType().parse(StringReader(name)))
        val context = mockk<ArgumentContext<Audience>> {
            every { argumentInput } returns name
        }

        return argument.resolve(context, parsed)
    }

    private suspend fun failureFor(name: String): String {
        val failure = assertFailsWith<CommandSyntaxException> { read(name) }
        val message = assertIs<ComponentLike>(failure.rawMessage).asComponent()
        val translation = message.children()
            .filterIsInstance<TranslatableComponent>()
            .single()
        val arguments = translation.arguments()
            .joinToString { argument -> argument.asComponent().plain() }

        return "${translation.key()}($arguments)"
    }
}
