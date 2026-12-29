package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.ProbeProtocol
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundCommandsPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundSystemChatPacket
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/**
 * Who sees the answers and failures of the command DSL on a real server, with two operators and the
 * console: `dslprobe` of the probe.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CommandReplyScenarioTest {

    private lateinit var scenario: ReproServer
    private lateinit var issuer: Bot
    private lateinit var target: Bot

    private val server get() = scenario.server

    private val isRegionized: Boolean
        get() {
            val serverJar = System.getProperty("surf.paperServerTest.serverJar").orEmpty()

            return "canvas" in serverJar.lowercase()
        }

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("command-reply")
        issuer = scenario.connect(ISSUER)
        target = scenario.connect(TARGET)
        issuer.packetMark()
        target.packetMark()
        server.sendConsoleCommand("op $ISSUER")
        server.sendConsoleCommand("op $TARGET")
        Thread.sleep(SETTLE_MILLIS)
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `without execute the player and the console get the reply themselves`() {
        val seen = watch { issuer.runCommand("dslprobe reply") }

        assertEquals(listOf(REPLY), seen.issuer)
        assertEquals(emptyList<String>(), seen.target)
        assertConsoleShows(seen, emptyList())

        val console = watch { server.sendConsoleCommand("dslprobe reply") }

        assertEquals(emptyList<String>(), console.issuer)
        assertEquals(emptyList<String>(), console.target)
        assertConsoleShows(console, listOf(REPLY))
    }

    @Test
    fun `execute as shows the reply to that player and not to the issuer`() {
        val byPlayer = watch { issuer.runCommand("execute as $TARGET run dslprobe reply") }

        assertEquals(emptyList<String>(), byPlayer.issuer)
        assertEquals(listOf(REPLY), byPlayer.target)
        assertConsoleShows(byPlayer, emptyList())

        val byConsole = watch { server.sendConsoleCommand("execute as $TARGET run dslprobe reply") }

        assertEquals(listOf(REPLY), byConsole.target)
        assertConsoleShows(byConsole, emptyList())
    }

    @Test
    fun `the issuer gets its own text if the command runs as another player`() {
        val byPlayer = watch { issuer.runCommand("execute as $TARGET run dslprobe warp") }

        assertEquals(listOf("$TARGET's warp was created."), byPlayer.issuer)
        assertEquals(listOf(OWN_WARP), byPlayer.target)

        val byConsole = watch { server.sendConsoleCommand("execute as $TARGET run dslprobe warp") }

        assertEquals(listOf(OWN_WARP), byConsole.target)
        assertEquals(emptyList<String>(), byConsole.issuer)
        assertConsoleShows(byConsole, listOf("$TARGET's warp was created."))
    }

    @Test
    fun `a command run as oneself shows only the reply and builds no second text`() {
        for (command in listOf("dslprobe warp", "execute as @s run dslprobe warp")) {
            val seen = watch { issuer.runCommand(command) }

            assertEquals(listOf(OWN_WARP), seen.issuer, command)
            assertEquals(emptyList<String>(), seen.target, command)
            assertEquals(0, seen.textsForSender, command)
        }

        val console = watch { server.sendConsoleCommand("dslprobe warp") }

        assertConsoleShows(console, listOf(OWN_WARP))
        assertEquals(0, console.textsForSender)
    }

    @Test
    fun `a reply after a suspension reaches the player the command runs as`() {
        val from = target.packetMark()
        issuer.runCommand("execute as $TARGET run dslprobe later")

        target.awaitPacket(
            ClientboundSystemChatPacket::class.java,
            "the reply after the suspension",
            from,
        ) { packet -> "Warp created later." in plain(packet.content) }
    }

    @Test
    fun `a failure is red for a player and has no prefix on the console`() {
        val from = issuer.packetMark()
        issuer.runCommand("dslprobe fail")
        val message = issuer.awaitPacket(
            ClientboundSystemChatPacket::class.java,
            "the failure",
            from,
        ) { packet -> FAILURE in plain(packet.content) }.content

        assertEquals(NamedTextColor.RED, message.color(), "$message")
        assertEquals(FAILURE, plain(message))

        val beforeConsole = server.mark()
        server.sendConsoleCommand("dslprobe fail")
        val line = server.awaitLine(FAILURE, from = beforeConsole)

        assertTrue(line.endsWith("]: $FAILURE"), line)

        val moved = watch { issuer.runCommand("execute as $TARGET run dslprobe fail") }

        assertEquals(listOf(FAILURE), moved.issuer)
        assertEquals(emptyList<String>(), moved.target)
    }

    @Test
    fun `no gamerule hides a reply or a failure and nobody else gets a copy`() {
        for (isEnabled in listOf(false, true)) {
            setGameRules(isEnabled)
            try {
                val reply = watch { issuer.runCommand("dslprobe reply") }
                val failure = watch { issuer.runCommand("dslprobe fail") }

                assertEquals(listOf(REPLY), reply.issuer, "gamerules $isEnabled")
                assertEquals(listOf(FAILURE), failure.issuer, "gamerules $isEnabled")
                assertEquals(emptyList<String>(), reply.target + failure.target)
                assertConsoleShows(reply, emptyList())
                assertConsoleShows(failure, emptyList())
            } finally {
                setGameRules(true)
            }
        }
    }

    @Test
    fun `a function with suppressed output gets no failure`() {
        assumeFalse(isRegionized, "SurfCanvas has no functions")
        loadFunctions()

        val seen = watch { issuerRunsFunction("silent_fail") }

        assertEquals(emptyList<String>(), seen.issuer)
        assertEquals(emptyList<String>(), seen.target)

        val console = watch { consoleRunsFunction("silent_fail") }

        assertEquals(emptyList<String>(), console.issuer + console.target)
        assertConsoleShows(console, emptyList())
    }

    @Test
    fun `a function with suppressed output gets no reply`() {
        assumeFalse(isRegionized, "SurfCanvas has no functions")
        loadFunctions()

        val seen = watch { issuerRunsFunction("silent_reply") }

        assertEquals(emptyList<String>(), seen.issuer)
        assertEquals(emptyList<String>(), seen.target)
        assertEquals(0, seen.textsForSender)

        val console = watch { consoleRunsFunction("silent_reply") }

        assertEquals(emptyList<String>(), console.issuer + console.target)
        assertConsoleShows(console, emptyList())
    }

    /**
     * Runs [action], waits until both bots and the console saw everything that it sent them, and
     * returns the answers and failures among it.
     */
    private fun watch(action: () -> Unit): Seen {
        val fromIssuer = issuer.packetMark()
        val fromTarget = target.packetMark()
        val fromConsole = server.mark()

        action()
        Thread.sleep(SETTLE_MILLIS)
        awaitEcho(issuer)
        awaitEcho(target)

        val console = server.lines().drop(fromConsole)
        val textEvent = "${ProbeProtocol.EVENT} dsl-to-sender"

        return Seen(
            issuer = answers(issuer, fromIssuer),
            target = answers(target, fromTarget),
            console = console.filter { line -> isAnswer(line) },
            textsForSender = console.count { line -> textEvent in line },
        )
    }

    private fun awaitEcho(bot: Bot) {
        val from = bot.packetMark()
        bot.runCommand("dslprobe echo sync")
        bot.awaitPacket(ClientboundSystemChatPacket::class.java, "the echo", from) { packet ->
            plain(packet.content) == "echo sync"
        }
    }

    private fun answers(bot: Bot, from: Int): List<String> {
        return bot.packets(ClientboundSystemChatPacket::class.java, from)
            .map { packet -> plain(packet.content) }
            .filter { text -> isAnswer(text) }
    }

    private fun isAnswer(text: String): Boolean {
        return "created" in text || FAILURE in text
    }

    private fun assertConsoleShows(seen: Seen, expected: List<String>) {
        assertEquals(expected.size, seen.console.size, "${seen.console}")

        for ((line, text) in seen.console.zip(expected)) {
            assertTrue(line.endsWith("]: $text"), line)
        }
    }

    /**
     * Runs the function [name] as the issuer and waits for its last line, which answers with
     * `sender.sendMessage` and so ignores that the function is silent.
     */
    private fun issuerRunsFunction(name: String) {
        val from = issuer.packetMark()
        issuer.runCommand("function $NAMESPACE:$name $MACRO_ARGUMENTS")
        issuer.awaitPacket(
            ClientboundSystemChatPacket::class.java,
            "the end of $name",
            from,
        ) { packet -> plain(packet.content) == "echo ran" }
    }

    private fun consoleRunsFunction(name: String) {
        val from = server.mark()
        server.sendConsoleCommand("function $NAMESPACE:$name $MACRO_ARGUMENTS")
        server.awaitLine("echo ran", from = from)
    }

    private fun setGameRules(isEnabled: Boolean) {
        for (rule in GAME_RULES) {
            server.sendConsoleCommand("gamerule $rule $isEnabled")
        }
        Thread.sleep(SETTLE_MILLIS)
    }

    /**
     * Adds a data pack with the functions of this test and reloads the server's data. Their lines
     * are macros, which are parsed when they run: the commands of a plugin that enabled after the
     * data was loaded are unknown to any other line.
     */
    private fun loadFunctions() {
        val pack = scenario.directory.resolve("world").resolve("datapacks").resolve(NAMESPACE)
        val functions = pack.resolve("data").resolve(NAMESPACE).resolve("function")

        functions.createDirectories()
        pack.resolve("pack.mcmeta").writeText(PACK_MCMETA)
        functions.resolve("silent_fail.mcfunction").writeText(
            $$"""
                $dslprobe $(fail)
                $execute as $$TARGET run dslprobe $(fail)
                $dslprobe echo $(ran)

            """.trimIndent(),
        )
        functions.resolve("silent_reply.mcfunction").writeText(
            $$"""
                $dslprobe $(reply)
                $execute as $$TARGET run dslprobe $(warp)
                $dslprobe echo $(ran)

            """.trimIndent(),
        )

        val from = issuer.packetMark()
        server.sendConsoleCommand("minecraft:reload")
        issuer.awaitPacket(ClientboundCommandsPacket::class.java, "the reloaded tree", from)
        Thread.sleep(SETTLE_MILLIS)
    }

    private fun plain(component: Component): String {
        return PlainTextComponentSerializer.plainText().serialize(component)
    }

    /**
     * The answers and failures that followed an action, and how often the text for the sender was
     * built.
     */
    private class Seen(
        val issuer: List<String>,
        val target: List<String>,
        val console: List<String>,
        val textsForSender: Int,
    )

    private companion object {
        const val ISSUER = "ReplyIssuer"
        const val TARGET = "ReplyTarget"
        const val REPLY = "Warp created."
        const val OWN_WARP = "Your warp was created."
        const val FAILURE = "No shop is open."
        const val NAMESPACE = "surfreply"
        const val MACRO_ARGUMENTS = """{fail:"fail",reply:"reply",warp:"warp",ran:"ran"}"""
        const val SETTLE_MILLIS = 1_500L

        val GAME_RULES = listOf(
            "send_command_feedback",
            "command_block_output",
            "log_admin_commands",
        )

        val PACK_MCMETA = """
            {
              "pack": {
                "description": "surf-api scenario test",
                "min_format": 82,
                "max_format": 1000
              }
            }
        """.trimIndent()
    }
}
