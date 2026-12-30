package dev.slne.surf.microservice.runtime.command.builtin

import dev.slne.surf.api.command.fail
import dev.slne.surf.api.command.sendReply
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandScope
import dev.slne.surf.microservice.runtime.health.HealthCheckResult
import dev.slne.surf.microservice.runtime.health.MicroserviceHealth

/**
 * Reports readiness. Fails with one line per unhealthy result, which makes `microservicectl health`
 * exit with `1`.
 */
internal class HealthCommand(
    private val health: MicroserviceHealth,
) : MicroserviceCommand("health") {
    override fun MicroserviceCommandScope.define() {
        description("Checks the readiness of all components.")

        executes {
            val results = health.checkAll()
            val failures = results.filterNot { it.isHealthy }

            if (failures.isNotEmpty()) {
                fail { error(describeFailures(failures)) }
            }

            val summary = if (results.isEmpty()) "healthy" else "healthy (${results.size} checks)"
            sendReply { success(summary) }
        }
    }

    private fun describeFailures(failures: List<HealthCheckResult>): String {
        return buildString {
            append("unhealthy")

            for (failure in failures) {
                append("\n- ${failure.displayName}: ${failure.message}")
            }
        }
    }
}
