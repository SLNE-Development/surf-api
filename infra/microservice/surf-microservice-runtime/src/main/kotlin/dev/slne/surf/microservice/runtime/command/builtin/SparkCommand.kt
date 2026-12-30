package dev.slne.surf.microservice.runtime.command.builtin

import dev.slne.surf.api.command.argument.greedyString
import dev.slne.surf.api.command.fail
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandScope
import dev.slne.surf.microservice.runtime.spark.MicroserviceSpark
import dev.slne.surf.microservice.runtime.spark.MicroserviceSparkCommandSender

/**
 * Runs a spark command with the given arguments, for example `spark health`, and sends its output
 * to the sender. Fails while spark is not running.
 */
internal class SparkCommand(private val spark: MicroserviceSpark) : MicroserviceCommand("spark") {
    override fun MicroserviceCommandScope.define() {
        description("Runs a spark profiler command.")

        val arguments = argument("arguments", greedyString().optional())

        executes {
            if (!spark.isRunning) {
                fail { error("spark is not running.") }
            }

            val words = arguments().orEmpty().split(' ').filter(String::isNotEmpty)
            val receiver = MicroserviceSparkCommandSender { message -> sendReply(message) }
            spark.executeCommand(receiver, words)
        }
    }
}
