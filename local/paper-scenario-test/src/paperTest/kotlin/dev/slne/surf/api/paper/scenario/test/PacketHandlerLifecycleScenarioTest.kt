package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.owner.OwnerProtocol
import org.junit.jupiter.api.*
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.div
import kotlin.io.path.writeText

/**
 * Follows the `@PacketHandler` bean of a plugin through its lifecycle on a real server: the
 * handler is registered at enable, the disable waits for a dispatch in flight, the handler is gone
 * after the disable, and a plugin whose enable failed has no handler left.
 *
 * The failed-enable scenario checks the end state only. Paper disables the plugin right after the
 * failed enable, and that disable removes the handlers as well, so the test does not tell the
 * cleanup in the enable path from the one in the disable path.
 *
 * The owner plugin of `local/paper-scenario-owner` holds the bean, because the probe has to stay
 * enabled to answer. A bot sends command suggestion requests, which the bean logs. The tour's
 * packet listener in the probe counts the same requests, so a missing log line of the owner proves
 * the owner's handler was removed and not that the packet never arrived.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class PacketHandlerLifecycleScenarioTest {

    private lateinit var scenario: ScenarioServer

    private val probe get() = scenario.probe

    private val server get() = scenario.server

    private val failEnableFile: Path
        get() = server.directory.path / "plugins" / OWNER / OwnerProtocol.FAIL_ENABLE_FILE

    @BeforeAll
    fun startServer() {
        scenario = ScenarioServer.start()
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            failEnableFile.deleteIfExists()
            scenario.close()
        }
    }

    @Test
    @Order(1)
    fun `a handler of a plugin bean is registered when the plugin is enabled`() {
        val bot = scenario.connect("Registered")

        bot.requestSuggestions(id = 1, text = "owner-fast")

        awaitOwnerLine(kind = OwnerProtocol.HANDLER_START, detail = "owner-fast")
        awaitOwnerLine(kind = OwnerProtocol.HANDLER_END, detail = "owner-fast")
    }

    @Test
    @Order(2)
    fun `disabling the plugin waits for a dispatch that is in flight`() {
        val bot = scenario.connect("InFlight")

        bot.requestSuggestions(id = 1, text = OwnerProtocol.SLOW_PREFIX)
        awaitOwnerLine(kind = OwnerProtocol.HANDLER_START, detail = OwnerProtocol.SLOW_PREFIX)

        val beforeDisable = server.mark()

        probe.request("disable-plugin", OWNER)

        val handlerEnd = awaitOwnerLine(
            kind = OwnerProtocol.HANDLER_END,
            detail = OwnerProtocol.SLOW_PREFIX,
            from = beforeDisable,
        )
        val lines = server.lines()
        val endIndex = lines.indexOf(handlerEnd)
        val hookIndex = lines.indexOfFirst { line ->
            "${OwnerProtocol.MARKER} ${OwnerProtocol.DISABLE_HOOK}" in line
        }

        assertTrue(hookIndex >= 0, "The disable hook never ran.")
        assertTrue(
            endIndex < hookIndex,
            "The disable hook ran at line $hookIndex, before the handler returned at line " +
                "$endIndex.",
        )
    }

    @Test
    @Order(3)
    fun `the handler of a disabled plugin no longer receives packets`() {
        val bot = scenario.connect("Disabled")

        assertUnhandledByOwner(bot, "owner-after-disable")
    }

    @Test
    @Order(4)
    fun `a failed enable leaves no handler of the plugin behind`() {
        scenario.stop()
        failEnableFile.parent.createDirectories()
        failEnableFile.writeText("")
        scenario.start()
        failEnableFile.deleteIfExists()

        awaitOwnerLine(kind = OwnerProtocol.ENABLE_FAILED, detail = null)

        val bot = scenario.connect("FailedEnable")

        assertUnhandledByOwner(bot, "owner-after-failed-enable")
    }

    /**
     * Sends [command] and checks that the owner's handler never logs it, although the packet
     * reached the dispatch.
     */
    private fun assertUnhandledByOwner(bot: Bot, command: String) {
        val before = server.mark()

        probe.packetListener("on")
        bot.requestSuggestions(id = 1, text = command)
        awaitUntil("the probe's listener to see $command") {
            probe.packetListener("counts").startsWith("suggestions=1 ")
        }
        probe.packetListener("off")

        val handled = server.lines()
            .drop(before)
            .filter { line -> "${OwnerProtocol.MARKER} ${OwnerProtocol.HANDLER_START}" in line }

        assertEquals(emptyList<String>(), handled)
    }

    /**
     * Waits for the owner's log line of [kind], with [detail] when given, at or after line [from].
     */
    private fun awaitOwnerLine(kind: String, detail: String?, from: Int = 0): String {
        val prefix = "${OwnerProtocol.MARKER} $kind"
        val description = "the owner line '$prefix' with detail '$detail'"

        return server.awaitLine(description, from = from) { line ->
            prefix in line && (detail == null || detail in line)
        }
    }

    private fun awaitUntil(description: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + AWAIT_TIMEOUT.toNanos()

        while (!condition()) {
            if (System.nanoTime() > deadline) {
                server.fail("Waited for $description.")
            }

            Thread.sleep(POLL.toMillis())
        }
    }

    private companion object {

        const val OWNER = "SurfScenarioOwner"

        val AWAIT_TIMEOUT: Duration = Duration.ofSeconds(10)

        val POLL: Duration = Duration.ofMillis(100)
    }
}
