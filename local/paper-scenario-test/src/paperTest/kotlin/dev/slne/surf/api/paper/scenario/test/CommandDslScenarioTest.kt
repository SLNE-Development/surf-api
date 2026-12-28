package dev.slne.surf.api.paper.scenario.test

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundCommandSuggestionsPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundCommandsPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundSystemChatPacket
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * The command DSL on a real server, driven by a bot and the console: `dslprobe` of the probe.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CommandDslScenarioTest {

    private lateinit var scenario: ReproServer
    private lateinit var bot: Bot

    private val server get() = scenario.server

    private val isRegionized: Boolean
        get() {
            val serverJar = System.getProperty("surf.paperServerTest.serverJar").orEmpty()

            return "canvas" in serverJar.lowercase()
        }

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("command-dsl")
        bot = scenario.connect(PLAYER)
        bot.packetMark()
        Thread.sleep(SETTLE_MILLIS)
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a command of a bean runs under its name, its namespace and a vanilla label`() {
        assertEquals("echo hello", answerTo("dslprobe echo hello"))
        assertEquals("echo vanilla", answerTo("seed echo vanilla"))
        assertEquals("echo namespaced", answerTo("surfscenarioprobe:dslprobe echo namespaced"))
        assertEquals("slow <abc>", answerTo("dslprobe slow abc"))
    }

    @Test
    fun `a failure reaches the player in red`() {
        val from = bot.packetMark()
        bot.runCommand("dslprobe fail")
        val message = bot.awaitPacket(
            ClientboundSystemChatPacket::class.java,
            "the failure",
            from,
        ) { packet -> "No shop is open." in plain(packet.content) }.content

        assertEquals(NamedTextColor.RED, message.color(), "$message")
    }

    @Test
    fun `the console needs a player and execute as gives it one on its thread`() {
        assertConsoleReply("dslprobe me", "A player is required to run this command here")
        assertConsoleReply("execute as $PLAYER run dslprobe me", "me $PLAYER owned=true")

        server.sendConsoleCommand("tp $PLAYER $FAR 80 $FAR")
        Thread.sleep(SETTLE_MILLIS)

        assertConsoleReply("execute as $PLAYER run dslprobe me", "me $PLAYER owned=true")
    }

    @Test
    fun `the console runs on the global region until execute moves it`() {
        // The global region owns no chunk, so it does not own the location of the console.
        assertConsoleReply("dslprobe thread", "thread global=true owned=${!isRegionized}")
        assertConsoleReply(
            "execute positioned $FAR 80 $FAR run dslprobe thread",
            "thread global=${!isRegionized} owned=true",
        )
    }

    @Test
    fun `a provider suggests with its tooltip`() {
        val from = bot.packetMark()
        bot.requestSuggestions(SUGGESTION_ID, "/dslprobe name ")
        val suggestions = bot.awaitPacket(
            ClientboundCommandSuggestionsPacket::class.java,
            "the suggestions",
            from,
        ) { packet -> packet.transactionId == SUGGESTION_ID }

        assertEquals(listOf("shop", "spawn"), suggestions.matches.toList())
        val tooltip = suggestions.tooltips[suggestions.matches.indexOf("spawn")]
        assertEquals("The spawn.", plain(tooltip))
        assertEquals(NamedTextColor.GREEN, tooltip.color())
    }

    @Test
    fun `many refreshes of one tick send one tree with the changed requirement`() {
        val opened = treeAfter("open")
        assertTrue("secret" in opened, "$opened")
        assertFalse("staff" in opened, "$opened")
        assertEquals("secret", answerTo("dslprobe secret"))

        val closed = treeAfter("closed")
        assertFalse("secret" in closed, "$closed")
        assertTrue("echo" in closed, "$closed")
    }

    @Test
    fun `the help shows the description and the usage`() {
        val from = server.mark()
        server.sendConsoleCommand("help dslprobe")

        server.awaitLine("Answers the scenario tests of the command DSL.", from = from)
        server.awaitLine("dslprobe echo <text>", from = from)
    }

    @Test
    fun `a disconnect cancels the pending suggestion requests`() {
        val leaver = scenario.connect(LEAVER)
        val from = server.mark()
        leaver.requestSuggestions(SUGGESTION_ID, "/dslprobe hang ")
        assertEquals("started", scenario.probe.awaitEvent(HANG_EVENT, LEAVER, from))

        val beforeQuit = server.mark()
        leaver.disconnect()

        assertEquals("cancelled", scenario.probe.awaitEvent(HANG_EVENT, LEAVER, beforeQuit))
    }

    @Test
    fun `a datapack reload keeps the commands`() {
        assumeFalse(isRegionized, "SurfCanvas has no datapack reload")
        val from = bot.packetMark()
        server.sendConsoleCommand("minecraft:reload")
        bot.awaitPacket(ClientboundCommandsPacket::class.java, "the reloaded tree", from) { tree ->
            "echo" in literalsOfProbeCommand(tree)
        }

        assertEquals("echo reloaded", answerTo("dslprobe echo reloaded"))
        assertEquals("echo again", answerTo("seed echo again"))
    }

    /**
     * Runs [command] as the bot and returns the first chat message that follows.
     */
    private fun answerTo(command: String): String {
        val from = bot.packetMark()
        bot.runCommand(command)
        val message = bot.awaitPacket(
            ClientboundSystemChatPacket::class.java,
            "an answer to /$command",
            from,
        )

        return plain(message.content)
    }

    private fun assertConsoleReply(command: String, reply: String) {
        val from = server.mark()
        server.sendConsoleCommand(command)

        server.awaitLine(reply, from = from)
    }

    /**
     * Switches `dslprobe secret` and returns the literals of `dslprobe` in the one tree that the
     * bot receives.
     */
    private fun treeAfter(state: String): Set<String> {
        val from = bot.packetMark()
        scenario.probe.request("dsl-secret", state)
        bot.awaitPacket(ClientboundCommandsPacket::class.java, "the new tree", from)
        Thread.sleep(SETTLE_MILLIS)

        val trees = bot.packets(ClientboundCommandsPacket::class.java, from)
        assertEquals(1, trees.size, "The bot received ${trees.size} trees")

        return literalsOfProbeCommand(trees.single())
    }

    private fun literalsOfProbeCommand(tree: ClientboundCommandsPacket): Set<String> {
        val nodes = tree.nodes
        val command = nodes[tree.firstNodeIndex].childIndices
            .map { index -> nodes[index] }
            .single { node -> node.name == "dslprobe" }

        return command.childIndices.mapTo(HashSet()) { index -> nodes[index].name.orEmpty() }
    }

    private fun plain(component: Component): String {
        return PlainTextComponentSerializer.plainText().serialize(component)
    }

    private companion object {
        const val PLAYER = "DslPlayer"
        const val LEAVER = "DslLeaver"
        const val HANG_EVENT = "dsl-hang"
        const val SUGGESTION_ID = 7
        const val FAR = 20_000
        const val SETTLE_MILLIS = 3_000L
    }
}
