package dev.slne.surf.nats.test.microservice.command

import dev.slne.surf.api.command.argument.greedyString
import dev.slne.surf.api.command.sendReply
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandScope
import dev.slne.surf.nats.test.common.proto.v1.BroadcastRequest
import dev.slne.surf.nats.test.common.proto.v1.PaperTestService
import org.springframework.stereotype.Component

/**
 * `broadcast <message>`: has the test Paper servers broadcast a message.
 */
@Component
class BroadcastCommand(private val paper: PaperTestService) : MicroserviceCommand("broadcast") {
    override fun MicroserviceCommandScope.define() {
        description("Broadcasts a message on the test Paper servers.")

        val message = argument("message", greedyString())

        executes {
            paper.broadcast(BroadcastRequest(message()))
            sendReply { success("broadcast sent") }
        }
    }
}
