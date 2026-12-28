package dev.slne.surf.api.command.contract

import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.command
import java.util.concurrent.atomic.AtomicBoolean

private val requirementSeesSender = CommandContractCase(
    "a requirement sees the sender and guards everything below its node",
) {
    val recorder = Recorder()
    val member = newSender()
    val guest = newSender()
    started(
        command("contract-lounge") {
            literal("vip") {
                requires { sender -> sender === member.audience }

                literal("enter") { executes { recorder.record("entered") } }
            }
        },
    )

    expectRefused(guest, recorder, "contract-lounge vip enter")
    expectValue(member, recorder, "contract-lounge vip enter", "entered")
}

private val requirementHidesSuggestions = CommandContractCase(
    "a refused literal and a command whose requirement throws are not suggested",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val member = newSender()
    val guest = newSender()
    started(
        command("contract-club") {
            literal("vip") {
                requires { sender -> sender === member.audience }

                executes { }
            }
        },
        command("contract-defect") {
            requires { error("The requirement of this case fails.") }

            executes { }
        },
    )

    expectEquals(emptyList(), completions(guest, "contract-club v"), "a refused literal")
    expectEquals(emptyList(), completions(guest, "contract-def"), "the defective command")
    expectEquals(
        listOf("contract-club vip"),
        completions(member, "contract-club v"),
        "the literal of an allowed sender",
    )
}

private val requirementCheckedAgain = CommandContractCase(
    "a requirement adds to a permission and is checked again when the command runs",
    setOf(CommandContractFeature.PERMISSIONS),
) {
    val recorder = Recorder()
    val isOpen = AtomicBoolean(true)
    started(
        command("contract-bank") {
            permission("contract.bank")
            requires { isOpen.get() }

            executes { recorder.record("open") }
        },
    )
    val customer = newSender("contract.bank")

    expectUnavailable(newSender(), recorder, "contract-bank")
    expectValue(customer, recorder, "contract-bank", "open")

    isOpen.set(false)

    expectUnavailable(customer, recorder, "contract-bank")
}

private val requirementRefreshed = CommandContractCase(
    "a changed requirement reaches the client after a refresh",
    setOf(CommandContractFeature.CLIENT_TREE),
) {
    val isRunning = AtomicBoolean(false)
    started(
        command("contract-event") {
            requires { isRunning.get() }

            executes { }
        },
    )
    val player = newSender()
    expectEquals(emptyList(), player.clientTree("contract-event"), "the tree before the event")

    isRunning.set(true)
    player.refreshClientTree()
    await("the command to appear") {
        player.clientTree("contract-event") == listOf("contract-event")
    }

    isRunning.set(false)
    player.refreshClientTree()
    await("the command to disappear") { player.clientTree("contract-event").isEmpty() }
}

private val requirementThrows = CommandContractCase(
    "a requirement that throws refuses the sender and leaves the other commands usable",
) {
    val recorder = Recorder()
    started(
        command("contract-faulty") {
            requires { error("The requirement of this case fails.") }

            executes { recorder.record("faulty") }
        },
        command("contract-intact") {
            executes { recorder.record("intact") }
        },
    )
    val player = newSender()

    expectUnavailable(player, recorder, "contract-faulty")
    expectValue(player, recorder, "contract-intact", "intact")
}

private val refusedLiteralBesideArgument = CommandContractCase(
    "a refused literal does not run, also where the line fits an argument beside it",
) {
    val recorder = Recorder()
    started(
        command("contract-moderate") {
            literal("reload") {
                requires { false }

                executes { recorder.record("reload") }
            }
            argument("target", word()) { target ->
                executes { recorder.record("target ${target()}") }
            }
        },
    )
    val player = newSender()

    player.run("contract-moderate reload")
    player.run("contract-moderate alex")

    await("the argument beside the literal to run") { "target alex" in recorder.values }
    expect("reload" !in recorder.values) { "The refused literal ran: ${recorder.values}." }
}

internal val requirementCases: List<CommandContractCase> = listOf(
    requirementSeesSender,
    requirementHidesSuggestions,
    requirementCheckedAgain,
    requirementRefreshed,
    requirementThrows,
    refusedLiteralBesideArgument,
)
