package dev.slne.surf.nats.test.microservice.command

import dev.slne.surf.api.command.argument.greedyString
import dev.slne.surf.api.command.sendReply
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandScope
import dev.slne.surf.nats.NatsClient
import dev.slne.surf.nats.test.common.proto.v1.TestChatEvent
import org.springframework.stereotype.Component

/**
 * `event <message>`: publishes a [TestChatEvent] that every listener of the test applications
 * receives.
 */
@Component
class EventCommand(private val client: NatsClient) : MicroserviceCommand("event") {
    override fun MicroserviceCommandScope.define() {
        description("Publishes a test chat event.")

        val message = argument("message", greedyString())

        executes {
            client.publish(TestChatEvent(origin = ORIGIN, message = message()))
            sendReply { success("event published") }
        }
    }

    private companion object {
        /**
         * The name this microservice carries in the events it publishes.
         */
        const val ORIGIN = "microservice"
    }
}
