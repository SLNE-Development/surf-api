package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.event.SurfEventBus
import dev.slne.surf.api.npc.SurfNpcs
import dev.slne.surf.api.npc.contract.NpcContract
import dev.slne.surf.api.npc.contract.NpcContractResult
import org.bukkit.Server
import org.bukkit.plugin.Plugin
import org.springframework.stereotype.Component
import kotlin.concurrent.thread

/**
 * `npc-contract cases` replies with the names of the cases of the [NpcContract], separated by `|`.
 *
 * `npc-contract run <case index> <port>` runs one case on a thread of its own, because a case
 * waits for server ticks, and replies at once. The case asks the scenario test listening on the
 * port for everything its players do, and ends with the request `done <outcome> <detail>`.
 */
@Component
class NpcContractAction(
    private val server: Server,
    private val plugin: Plugin,
    private val npcs: SurfNpcs,
    private val eventBus: SurfEventBus,
) : ProbeAction {

    private val log = logger()

    override val name = "npc-contract"

    override suspend fun run(arguments: List<String>): String {
        return when (val verb = arguments.first()) {
            "cases" -> NpcContract.cases.joinToString("|") { it.name }
            "run" -> {
                val (caseIndex, port) = arguments.drop(1).map(String::toInt)
                start(caseIndex, port)

                "started"
            }

            else -> throw IllegalArgumentException("no verb $verb")
        }
    }

    private fun start(caseIndex: Int, port: Int) {
        val classLoader = javaClass.classLoader

        thread(name = "npc-contract", isDaemon = true, contextClassLoader = classLoader) {
            try {
                NpcBridge(port).use { bridge -> run(caseIndex, bridge) }
            } catch (e: Exception) {
                log.atSevere()
                    .withCause(e)
                    .log("The NPC contract case %s lost its scenario test", caseIndex)
            }
        }
    }

    private fun run(caseIndex: Int, bridge: NpcBridge) {
        val result = NpcContract.run(NpcContract.cases[caseIndex]) {
            ServerNpcContractHarness(
                server = server,
                plugin = plugin,
                npcs = npcs,
                eventBus = eventBus,
                bridge = bridge,
                caseIndex = caseIndex,
            )
        }

        when (result) {
            NpcContractResult.Passed -> bridge.send("done", "passed", "")
            is NpcContractResult.Skipped -> bridge.send("done", "skipped", result.reason)
            is NpcContractResult.Failed -> {
                val trace = result.failure.stackTraceToString()

                bridge.send("done", "failed", trace.take(MAX_TRACE_LENGTH))
            }
        }
    }

    private companion object {
        const val MAX_TRACE_LENGTH = 20_000
    }
}
