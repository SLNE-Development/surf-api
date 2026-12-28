package dev.slne.surf.api.command.contract

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.argument.greedyString
import dev.slne.surf.api.command.argument.integer
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.command
import net.kyori.adventure.audience.Audience

private val nestedAliases = CommandContractCase("literals nest and answer to their aliases") {
    val recorder = Recorder()
    started(
        command("contract-home", "contract-h") {
            literal("bed", "b") {
                literal("show") { executes { recorder.record("bed") } }
            }
            literal("list") { executes { recorder.record("list") } }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-home bed show", "bed")
    expectValue(player, recorder, "contract-h b show", "bed")
    expectValue(player, recorder, "contract-h list", "list")
}

private val suggestedAliases = CommandContractCase(
    "literals and their aliases are suggested",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    started(
        command("contract-base") {
            literal("home", "h") { executes { } }
            literal("list") { executes { } }
        },
    )

    expectEquals(
        listOf("contract-base h", "contract-base home", "contract-base list"),
        completions(newSender(), "contract-base "),
        "the literals and their aliases",
    )
}

private val helpShowsCommand = CommandContractCase(
    "the help shows the description and the usage of a command",
    setOf(CommandContractFeature.HELP),
) {
    started(
        command("contract-manual") {
            description("Shows the manual.")

            literal("page") {
                argument("number", integer())

                executes { }
            }
            literal("index") { executes { } }
        },
    )

    val help = helpOf("contract-manual")

    expect(help != null) { "The help has no entry for the command." }
    expectEquals("Shows the manual.", help?.description, "the description")
    val usage = help?.usage.orEmpty()
    expect("page" in usage && "index" in usage) { "The usage '$usage' leaves out a literal." }
}

private val rawNodeRuns = CommandContractCase(
    "a plain Brigadier node runs beside the commands of the DSL",
) {
    val recorder = Recorder()
    started(
        command("contract-raw") {
            literal("dsl") { executes { recorder.record("dsl") } }
            rawNode {
                LiteralArgumentBuilder.literal<Any>("plain")
                    .executes {
                        recorder.record("plain")
                        1
                    }
                    .build()
            }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-raw dsl", "dsl")
    expectValue(player, recorder, "contract-raw plain", "plain")
}

private val wrongDefinition = CommandContractCase(
    "a wrong definition fails its registration with the path",
) {
    val greedyFirst = command<Audience>("contract-greedy") {
        argument("text", greedyString()) {
            argument("next", word()) { executes { } }
        }
    }
    val withoutExecutor = command<Audience>("contract-empty") {
        literal("sub") { }
    }

    val afterGreedy = expectFailure<CommandDefinitionException>("an argument after a greedy one") {
        registry.register(greedyFirst)
    }
    val missing = expectFailure<CommandDefinitionException>("a path without an executor") {
        registry.register(withoutExecutor)
    }

    expect("/contract-greedy <text> <next>" in afterGreedy.message.orEmpty()) {
        "The failure '${afterGreedy.message}' does not name the path."
    }
    expect("/contract-empty sub" in missing.message.orEmpty()) {
        "The failure '${missing.message}' does not name the path."
    }
}

private val takenLabel = CommandContractCase("a label that another command has is refused") {
    val recorder = Recorder()
    registry.register(command("contract-taken") { executes { recorder.record("first") } })
    val second = command<Audience>("contract-other", "contract-taken") {
        executes { recorder.record("second") }
    }

    expectFailure<CommandDefinitionException>("a taken label") { registry.register(second) }
    start()
    val player = newSender()

    expectValue(player, recorder, "contract-taken", "first")
    expectUnavailable(player, recorder, "contract-other")
}

private val lateRegistration = CommandContractCase(
    "a command registered after the start is refused",
) {
    val recorder = Recorder()
    started(command("contract-early") { executes { recorder.record("early") } })
    val late = command<Audience>("contract-late") { executes { recorder.record("late") } }

    expectFailure<IllegalStateException>("a late registration") { registry.register(late) }

    expectUnavailable(newSender(), recorder, "contract-late")
}

internal val structureCases: List<CommandContractCase> = listOf(
    nestedAliases,
    suggestedAliases,
    helpShowsCommand,
    rawNodeRuns,
    wrongDefinition,
    takenLabel,
    lateRegistration,
)
