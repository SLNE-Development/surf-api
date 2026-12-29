package dev.slne.surf.api.minestom.server.impl.command.surf

import dev.slne.surf.api.command.contract.CommandContract
import dev.slne.surf.api.command.contract.CommandContractResult
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory

@EnvTest
class MinestomCommandContractTest {

    @TestFactory
    fun contract(env: Env): List<DynamicTest> {
        return CommandContract.cases.map { case ->
            dynamicTest(case.name) {
                val result = CommandContract.run(case) { MinestomCommandContractHarness(env) }

                when (result) {
                    CommandContractResult.Passed -> {}
                    is CommandContractResult.NotOffered -> Assumptions.abort(result.reason)
                    is CommandContractResult.Failed -> throw result.failure
                }
            }
        }
    }
}
