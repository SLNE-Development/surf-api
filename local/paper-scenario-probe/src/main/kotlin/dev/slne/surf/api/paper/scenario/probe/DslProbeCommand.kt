package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.command.*
import dev.slne.surf.api.command.argument.greedyString
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.paper.command.*
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Server
import org.bukkit.entity.Player
import org.springframework.stereotype.Component as SpringComponent

/**
 * `dslprobe`, which replaces the vanilla `seed` as well: a command of the command DSL that the
 * scenario tests run.
 */
@SpringComponent
class DslProbeCommand(private val switch: DslProbeSwitch) : PaperCommand("dslprobe", "seed") {

    private val log = logger()

    override fun PaperCommandScope.define() {
        description("Answers the scenario tests of the command DSL.")

        literal("echo") {
            val text = argument("text", greedyString())

            executes { sender.sendMessage(Component.text("echo ${text()}")) }
        }
        literal("fail") { executes { fail(Component.text("No shop is open.")) } }
        literal("reply") { executes { sendReply { success("Warp created.") } } }
        literal("warp") {
            executes {
                val owner = executor?.name

                sendReply(
                    toSender = {
                        log.atInfo()
                            .log("%s dsl-to-sender %s", ProbeProtocol.EVENT, owner)

                        success("$owner's warp was created.")
                    },
                ) {
                    success("Your warp was created.")
                }
            }
        }
        literal("later") {
            executes {
                delay(DELAY_MILLIS)
                sendReply(Component.text("Warp created later."))
            }
        }
        literal("me") {
            executes {
                val player = playerOrThrow()
                val isOwned = Bukkit.isOwnedByCurrentRegion(player)

                sender.sendMessage(Component.text("me ${player.name} owned=$isOwned"))
            }
        }
        literal("thread") {
            executes {
                val isGlobal = Bukkit.isGlobalTickThread()
                val isOwned = Bukkit.isOwnedByCurrentRegion(location)

                sender.sendMessage(Component.text("thread global=$isGlobal owned=$isOwned"))
            }
        }
        literal("slow") {
            val value = argument("value", word().parse { value -> parseSlowly(value) })

            executes { sender.sendMessage(Component.text("slow ${value()}")) }
        }
        literal("name") {
            val suggested = word().suggestsWith {
                delay(DELAY_MILLIS)
                suggest("spawn", tooltip = Component.text("The spawn.", NamedTextColor.GREEN))
                suggest("shop")
            }

            argument("name", suggested) { name ->
                executes { sender.sendMessage(Component.text("name ${name()}")) }
            }
        }
        literal("hang") {
            val held = word().suggestsWith { holdUntilCancelled() }
            val value = argument("value", held)

            executes { sender.sendMessage(Component.text("hang ${value()}")) }
        }
        literal("secret") {
            requires { switch.isOpen }
            executes { sender.sendMessage(Component.text("secret")) }
        }
        literal("staff") {
            // Throws for the placeholder sender that Paper builds its help with.
            requires { sender -> (sender as Player).isOp }
            executes { sender.sendMessage(Component.text("staff")) }
        }
    }

    private suspend fun parseSlowly(value: String): String {
        delay(DELAY_MILLIS)

        return "<$value>"
    }

    private suspend fun SuggestionContext<*>.holdUntilCancelled() {
        val player = (sender as Player).name

        logHang(player, "started")
        try {
            awaitCancellation()
        } finally {
            logHang(player, "cancelled")
        }
    }

    private fun logHang(player: String, state: String) {
        log.atInfo()
            .log("%s dsl-hang %s %s", ProbeProtocol.EVENT, player, state)
    }

    private companion object {
        const val DELAY_MILLIS = 50L
    }
}

/**
 * Whether `dslprobe secret` is open.
 */
@SpringComponent
class DslProbeSwitch {
    @Volatile
    var isOpen = false
}

/**
 * `dsl-secret <open|closed>`: switches `dslprobe secret` and asks 50 times in one tick to refresh
 * the commands of every player.
 */
@SpringComponent
class DslSecretProbe(
    private val switch: DslProbeSwitch,
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "dsl-secret"

    override suspend fun run(arguments: List<String>): String {
        withContext(dispatchers.main) {
            switch.isOpen = arguments.single() == "open"

            repeat(REFRESH_CALLS) { server.refreshCommands() }
        }

        return "ok"
    }

    private companion object {
        const val REFRESH_CALLS = 50
    }
}
