package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.*
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.DynamicTest.dynamicTest

/**
 * The NPC contract on a real server: the cases run in the probe plugin, and their players are bots
 * of this test, which report what their clients show.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NpcContractScenarioTest {

    private lateinit var scenario: ScenarioServer
    private lateinit var bridge: NpcContractBridge

    @BeforeAll
    fun startServer() {
        scenario = ScenarioServer.start()
        bridge = NpcContractBridge(scenario)
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            bridge.close()
            scenario.close()
        }
    }

    @TestFactory
    fun contract(): List<DynamicTest> {
        val caseNames = scenario.probe.request("npc-contract", "cases").split('|')
        val cases = caseNames.mapIndexed { index, name -> dynamicTest(name) { run(index) } }
        val noErrors = dynamicTest("no case causes a server error") {
            assertEquals(emptyList<String>(), scenario.server.errorLines(EXPECTED_ERRORS))
        }

        return cases + noErrors
    }

    private fun run(caseIndex: Int) {
        scenario.probe.request("npc-contract", "run", caseIndex, bridge.port)
        val outcome = bridge.serve()

        when (outcome.kind) {
            "passed" -> {}
            "skipped" -> Assumptions.abort<Unit>(outcome.detail)
            else -> fail<Unit>(outcome.detail)
        }
    }

    private companion object {
        /**
         * What one case provokes on purpose: a click handler that throws.
         */
        val EXPECTED_ERRORS = listOf("A click handler of the NPC", "The handler fails.")
    }
}
