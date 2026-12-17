package dev.slne.surf.api.paper.scenario.probe

import dev.jorel.commandapi.CommandAPICommand
import dev.slne.surf.api.paper.command.executors.playerExecutorSuspend
import dev.slne.surf.api.spring.SpringComponent
import org.bukkit.Server
import java.util.concurrent.CopyOnWriteArrayList

/**
 * What the `fr0039` command's executor body saw: for each run, whether the thread that ran it owns
 * the player who sent the command, and the thread's name.
 */
@SpringComponent
class Fr0039ExecutorState {

    val runs = CopyOnWriteArrayList<String>()
}

/**
 * `fr0039`: a command with a suspending player executor on its default scope that records whether
 * its body runs on a thread that owns the sender.
 */
@SpringComponent
class Fr0039Command(
    state: Fr0039ExecutorState,
    server: Server,
) : CommandAPICommand("fr0039") {

    init {
        playerExecutorSuspend { player, _ ->
            val isOwner = server.isOwnedByCurrentRegion(player)
            val thread = Thread.currentThread().name.replace(' ', '_')

            state.runs += "owned=$isOwner,thread=$thread"
        }
    }
}

/**
 * `fr0039-state`: how often the `fr0039` command ran and what each run saw, as
 * `runs=<n> <owned=<boolean>,thread=<name> ...>`.
 */
@SpringComponent
class Fr0039StateProbe(private val state: Fr0039ExecutorState) : ProbeAction {

    override val name = "fr0039-state"

    override suspend fun run(arguments: List<String>): String {
        val runs = state.runs.toList()

        return "runs=${runs.size} ${runs.joinToString(" ")}".trim()
    }
}
