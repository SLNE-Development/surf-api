package dev.slne.surf.microservice.runtime.command.builtin

import dev.slne.surf.api.command.sendReply
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandScope

internal class ExitCommand : MicroserviceCommand("exit", "quit") {
    override fun MicroserviceCommandScope.define() {
        description("Shuts down the microservice.")

        executes {
            sendReply { info("Shutting down the microservice...") }
            sender.requestShutdown()
        }
    }
}
