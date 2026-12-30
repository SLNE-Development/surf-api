package dev.slne.surf.microservice.runtime.command

import dev.slne.surf.api.command.contract.CommandContract
import dev.slne.surf.api.command.contract.CommandContractResult
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory

class MicroserviceCommandContractTest {

    @TestFactory
    fun contract(): List<DynamicTest> {
        return CommandContract.cases.map { case ->
            dynamicTest(case.name) {
                val result = CommandContract.run(case, ::MicroserviceCommandContractHarness)

                when (result) {
                    CommandContractResult.Passed -> {}
                    is CommandContractResult.NotOffered -> Assumptions.abort(result.reason)
                    is CommandContractResult.Failed -> throw result.failure
                }
            }
        }
    }
}
