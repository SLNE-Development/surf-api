package dev.slne.surf.surfapi.bukkit.test.command.subcommands

import dev.jorel.commandapi.CommandAPICommand
import dev.slne.surf.api.paper.SurfApiPaper
import dev.slne.surf.api.paper.command.executors.anyExecutorSuspend
import dev.slne.surf.api.paper.time.SkipOperations
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.bukkit.Bukkit

class SmoothTimeSkip(name: String) : CommandAPICommand(name) {
    init {
        anyExecutorSuspend { sender, _ ->
            coroutineScope {
                Bukkit.getWorlds()
                    .filter { world -> world.defaultClock != null }
                    .map { world ->
                        async {
                            SurfApiPaper.instance.skipTimeSmoothly(world, SkipOperations.NEXT_DAY)
                        }
                    }
                    .awaitAll()
            }

            sender.sendMessage("Time skipped smoothly")
        }
    }
}
