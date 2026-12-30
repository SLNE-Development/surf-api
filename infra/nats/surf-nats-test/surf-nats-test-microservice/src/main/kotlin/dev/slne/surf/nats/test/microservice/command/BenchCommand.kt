package dev.slne.surf.nats.test.microservice.command

import dev.slne.surf.api.command.argument.choice
import dev.slne.surf.api.command.argument.integer
import dev.slne.surf.api.command.sendReply
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandScope
import dev.slne.surf.nats.NatsClient
import dev.slne.surf.nats.service
import dev.slne.surf.nats.test.common.Benchmark
import dev.slne.surf.nats.test.common.proto.v1.EchoRequest
import dev.slne.surf.nats.test.common.proto.v1.FindPlayerRequest
import dev.slne.surf.nats.test.common.proto.v1.MicroserviceTestService
import dev.slne.surf.nats.test.common.proto.v1.PaperTestService
import org.springframework.stereotype.Component

/**
 * `bench [find|echo] [iterations] [warmup] [concurrency]`: measures the latency of a service call
 * over NATS.
 *
 * `echo` calls this microservice's own service through the client, so the call travels over NATS
 * like a call from another application; `find` calls the test Paper servers.
 */
@Component
class BenchCommand(
    private val client: NatsClient,
    private val paper: PaperTestService,
) : MicroserviceCommand("bench") {
    /**
     * Resolved on first use: the client connects only after the context started, and a service call
     * needs the connection.
     */
    private val self by lazy { client.service<MicroserviceTestService>() }

    override fun MicroserviceCommandScope.define() {
        description("Benchmarks a service call.")

        val kind = argument("kind", choice("find", "echo").default("find"))
        val iterations = argument("iterations", integer(min = 1).default(DEFAULT_ITERATIONS))
        val warmup = argument("warmup", integer(min = 0).default(DEFAULT_WARMUP))
        val concurrency = argument("concurrency", integer(min = 1).default(DEFAULT_CONCURRENCY))

        executes {
            val call: suspend () -> Unit = when (kind()) {
                "echo" -> EchoRequest("ping").let { request -> { self.echo(request) } }
                else -> FindPlayerRequest("nobody").let { request -> { paper.findPlayer(request) } }
            }

            sendReply {
                info(
                    "bench ${kind()}: warmup ${warmup()}, iterations ${iterations()}, " +
                        "concurrency ${concurrency()} ...",
                )
            }
            val report = Benchmark.run(
                name = "microservice -> ${kind()}",
                warmup = warmup(),
                iterations = iterations(),
                concurrency = concurrency(),
                call = call,
            )
            for (line in report.lines()) {
                sendReply { info(line) }
            }
        }
    }

    private companion object {
        const val DEFAULT_ITERATIONS = 2_000
        const val DEFAULT_WARMUP = 1_000
        const val DEFAULT_CONCURRENCY = 1
    }
}
