package dev.slne.surf.microservice.runtime.command.builtin

import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandRegistrar
import dev.slne.surf.microservice.runtime.health.MicroserviceHealth
import dev.slne.surf.microservice.runtime.spark.MicroserviceSpark

/**
 * Creates the commands every microservice has: `exit`, `health`, `help` and `spark`.
 */
internal fun builtinCommands(
    health: MicroserviceHealth,
    spark: MicroserviceSpark,
    commands: MicroserviceCommandRegistrar,
): List<MicroserviceCommand> {
    return listOf(ExitCommand(), HealthCommand(health), HelpCommand(commands), SparkCommand(spark))
}
