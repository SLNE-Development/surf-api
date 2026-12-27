package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.contract.NpcContract
import dev.slne.surf.api.npc.contract.NpcContractCase
import dev.slne.surf.api.npc.contract.NpcContractResult
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.test.*

class FakePlatformContractTest {

    private val failingCase = NpcContractCase("a case") { error("The case fails.") }

    @TestFactory
    fun contract(): List<DynamicTest> {
        return NpcContract.cases.map { case ->
            dynamicTest(case.name) {
                when (val result = NpcContract.run(case, newHarness = ::FakeNpcContractHarness)) {
                    NpcContractResult.Passed -> {}
                    is NpcContractResult.Skipped -> Assumptions.abort(result.reason)
                    is NpcContractResult.Failed -> throw result.failure
                }
            }
        }
    }

    @Test
    fun `every case has a name of its own`() {
        val names = NpcContract.cases.map { it.name }

        assertEquals(names.distinct(), names)
    }

    @Test
    fun `a failing case is reported with its failure and closes its harness`() {
        val harness = FakeNpcContractHarness()

        val result = NpcContract.run(failingCase, newHarness = { harness })

        assertEquals("The case fails.", assertIs<NpcContractResult.Failed>(result).failure.message)
        assertTrue(harness.isClosed)
    }

    @Test
    fun `a skipped case is reported with its reason and gets no harness`() {
        val skipped = NpcContract.cases.first()

        val result = NpcContract.run(
            case = skipped,
            skips = mapOf(skipped.name to "The platform has no chunks."),
            newHarness = { fail("A skipped case must not run.") },
        )

        assertEquals(NpcContractResult.Skipped("The platform has no chunks."), result)
        assertContains(result.toString(), "The platform has no chunks.")
    }

    @Test
    fun `a skip without a reason or of an unknown case is refused`() {
        val skipped = NpcContract.cases.first()

        assertFailsWith<IllegalArgumentException> {
            run(skipped, mapOf(skipped.name to " "))
        }
        assertFailsWith<IllegalArgumentException> {
            run(skipped, mapOf("no such case" to "The platform has no chunks."))
        }
    }

    private fun run(case: NpcContractCase, skips: Map<String, String>): NpcContractResult {
        return NpcContract.run(case = case, skips = skips, newHarness = ::FakeNpcContractHarness)
    }
}
