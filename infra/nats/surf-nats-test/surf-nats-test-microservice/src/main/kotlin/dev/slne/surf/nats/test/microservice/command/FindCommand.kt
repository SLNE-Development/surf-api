package dev.slne.surf.nats.test.microservice.command

import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.sendReply
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandScope
import dev.slne.surf.nats.rpc.getOrNull
import dev.slne.surf.nats.test.common.proto.v1.FindPlayerRequest
import dev.slne.surf.nats.test.common.proto.v1.PaperTestService
import org.springframework.stereotype.Component
import kotlin.time.measureTimedValue

/**
 * `find <player>`: asks the test Paper servers where a player is.
 */
@Component
class FindCommand(private val paper: PaperTestService) : MicroserviceCommand("find") {
    override fun MicroserviceCommandScope.define() {
        description("Finds a player on the test Paper servers.")

        val player = argument("player", word())

        executes {
            val (answer, took) = measureTimedValue {
                paper.findPlayer(FindPlayerRequest(player()))
            }
            sendReply { info("find -> ${answer.getOrNull()?.info ?: "none"} ($took)") }
        }
    }
}
