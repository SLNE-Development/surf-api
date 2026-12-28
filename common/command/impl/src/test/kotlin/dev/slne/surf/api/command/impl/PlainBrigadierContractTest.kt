package dev.slne.surf.api.command.impl

import dev.slne.surf.api.command.SurfCommandRegistry
import dev.slne.surf.api.command.contract.*
import dev.slne.surf.api.command.filter
import dev.slne.surf.api.command.impl.registration.CommandLabels
import dev.slne.surf.api.command.map
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.test.*

class PlainBrigadierContractTest {

    private val failingCase = CommandContractCase("a case") { error("The case fails.") }

    @TestFactory
    fun contract(): List<DynamicTest> {
        val labels = CommandLabels()

        return CommandContract.cases.map { case ->
            dynamicTest(case.name) {
                val result = CommandContract.run(case) { PlainBrigadierContractHarness(labels) }

                when (result) {
                    CommandContractResult.Passed -> {}
                    is CommandContractResult.NotOffered -> Assumptions.abort(result.reason)
                    is CommandContractResult.Failed -> throw result.failure
                }
            }
        }
    }

    @Test
    fun `a platform without any feature runs every case that needs none`() {
        val results = CommandContract.cases.map { case ->
            case to CommandContract.run(case) { BarePlatformHarness() }
        }

        for ((case, result) in results) {
            if (case.features.isEmpty()) {
                assertEquals(CommandContractResult.Passed, result, case.name)
            } else {
                assertIs<CommandContractResult.NotOffered>(result, case.name)
            }
        }
    }

    @Test
    fun `a platform that forwards unknown commands without a message passes every case`() {
        val notPassed = CommandContract.cases.filter { case ->
            val result = CommandContract.run(case) {
                PlainBrigadierContractHarness(forwardsUnknownCommands = true)
            }

            result != CommandContractResult.Passed
        }

        assertEquals(emptyList(), notPassed.map { it.name })
    }

    @Test
    fun `every case has a name of its own`() {
        val names = CommandContract.cases.map { it.name }

        assertEquals(names.distinct(), names)
    }

    @Test
    fun `a failing case is reported with its failure and closes its harness`() {
        var isClosed = false
        val platform = PlainBrigadierContractHarness()
        val harness = object : CommandContractHarness by platform {
            override fun close() {
                platform.close()
                isClosed = true
            }
        }

        val result = CommandContract.run(failingCase) { harness }

        val failure = assertIs<CommandContractResult.Failed>(result).failure
        assertEquals("The case fails.", failure.message)
        assertTrue(isClosed)
    }

    @Test
    fun `a case that needs a missing feature is not offered and reports the reason`() {
        val needsHelp = CommandContractCase("help", setOf(CommandContractFeature.HELP)) {
            error("A case that is not offered must not run.")
        }

        val result = CommandContract.run(needsHelp) { BarePlatformHarness() }

        assertEquals(CommandContractResult.NotOffered("A bare platform has no HELP."), result)
        assertContains(result.toString(), "A bare platform has no HELP.")
    }

    @Test
    fun `a missing feature without a reason fails the case`() {
        val needsHelp = CommandContractCase("help", setOf(CommandContractFeature.HELP)) { }
        val harness = object : CommandContractHarness by PlainBrigadierContractHarness() {
            override val missingFeatures = mapOf(CommandContractFeature.HELP to " ")
        }

        val result = CommandContract.run(needsHelp) { harness }

        assertIs<IllegalArgumentException>(assertIs<CommandContractResult.Failed>(result).failure)
    }

    /**
     * A platform that offers no feature and implements nothing that belongs to one.
     */
    private class BarePlatformHarness(
        private val platform: CommandContractHarness = PlainBrigadierContractHarness(),
    ) : CommandContractHarness {
        override val missingFeatures = CommandContractFeature.entries.associateWith { feature ->
            "A bare platform has no $feature."
        }

        override val registry: SurfCommandRegistry<Audience> get() = platform.registry

        override fun start() {
            platform.start()
        }

        override fun newSender(vararg permissions: String): CommandContractSender {
            require(permissions.isEmpty()) { "A bare platform has no permissions." }

            return BareSender(platform.newSender())
        }

        override fun advance() {
            platform.advance()
        }

        override fun close() {
            platform.close()
        }
    }

    private class BareSender(private val sender: CommandContractSender) : CommandContractSender {
        override val audience: Audience get() = sender.audience

        override val messages: List<Component> get() = sender.messages

        override fun run(line: String): Int? {
            return if (sender.run(line) == null) null else 1
        }
    }
}
