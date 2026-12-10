package dev.slne.surf.nats.gradle.weaver

import dev.slne.surf.nats.gradle.testkit.TarGz
import dev.slne.surf.nats.gradle.testkit.TestBuild
import dev.slne.surf.nats.gradle.testkit.TestBuild.Companion.CONTRACT_PATH
import dev.slne.surf.nats.gradle.testkit.TestKitSupport
import dev.slne.surf.nats.gradle.testkit.outcome
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.gradle.testkit.runner.UnexpectedBuildFailure
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * FR-0072: a published module without `.proto` files shares the weaver coordinate of its contract
 * sibling, so the compatibility check compares its empty sources with the sibling's release.
 */
internal class FR0072ReproTest : TestKitSupport() {

    private val group = "dev.slne.demo"
    private val name = "demo"

    private fun contractModuleAndProtoLessPublishedConsumer(consumerSettings: String = "") {
        build.settings("a", "b", rootName = name)
        build.script("allprojects { group = '$group'; version = '1.1.0' }")
        build.script("${TestBuild.PLUGIN}\n${TestBuild.PUBLISHING}", project = "a")
        build.proto(
            CONTRACT_PATH,
            TestBuild.contract("message A { required int64 id = 1; }"),
            project = "a",
        )
        build.script(
            """
            ${TestBuild.PLUGIN}
            ${TestBuild.PUBLISHING}
            ${weaverStub()}
            $consumerSettings
            """,
            project = "b",
        )

        stub.versions(group, name, "1.0.0" to false)
        stub.archive(
            group,
            name,
            "1.0.0",
            TarGz.create(
                mapOf(CONTRACT_PATH to TestBuild.contract("message A { required int64 id = 1; }")),
            ),
        )
    }

    private fun runConsumerCheck(): BuildResult {
        return try {
            build.run(":b:checkSurfNatsCompatibility")
        } catch (failure: UnexpectedBuildFailure) {
            failure.buildResult
        }
    }

    @Test
    fun `a published module without protos does not run the compatibility check`() {
        contractModuleAndProtoLessPublishedConsumer()

        val result = runConsumerCheck()

        assertEquals(
            TaskOutcome.SKIPPED,
            result.outcome(":b:checkSurfNatsCompatibility"),
            result.output,
        )
    }

    @Test
    fun `a published module without protos does not download the sibling's baseline`() {
        contractModuleAndProtoLessPublishedConsumer()

        runConsumerCheck()

        assertEquals(emptyList(), stub.requests.toList())
    }

    @Test
    fun `a module without protos and with an explicit baseline still runs the check`() {
        contractModuleAndProtoLessPublishedConsumer("surfNats { compatibilityBaseline('1.0.0') }")

        val result = runConsumerCheck()

        assertEquals(TaskOutcome.SUCCESS, result.outcome(":b:fetchSurfNatsBaseline"), result.output)
        assertEquals(
            TaskOutcome.FAILED,
            result.outcome(":b:checkSurfNatsCompatibility"),
            result.output,
        )
        assertTrue(
            result.output.contains("surf-nats contracts are incompatible with the baseline"),
            result.output,
        )
    }
}
