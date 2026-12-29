package dev.slne.surf.api.command.contract

import dev.slne.surf.api.command.argument.integer
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.fail
import dev.slne.surf.api.command.parse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.yield
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import java.util.concurrent.atomic.AtomicBoolean

private const val CLOSED = "The shop is closed."

private val executorReadsContext = CommandContractCase(
    "an executor reads its sender, its input and Brigadier's context",
) {
    val recorder = Recorder()
    val player = newSender()
    started(
        command("contract-whoami") {
            val name = argument("name", word())

            executes {
                val isSender = sender === player.audience

                recorder.record(listOf(isSender, input, name(), brigadier.input))
            }
        },
    )

    expectValue(
        player,
        recorder,
        "contract-whoami alex",
        listOf(true, "contract-whoami alex", "alex", "contract-whoami alex"),
    )
}

private val executorSuspends = CommandContractCase(
    "an executor that suspends runs to its end and reports 1",
) {
    val gate = CompletableDeferred<Unit>()
    val isFinished = AtomicBoolean()
    started(
        command("contract-slow") {
            executes {
                gate.await()
                isFinished.set(true)
            }
        },
    )

    expectEquals(1, newSender().run("contract-slow"), "the result of a suspended executor")
    expect(!isFinished.get()) { "The executor did not suspend." }

    gate.complete(Unit)
    await("the executor to finish") { isFinished.get() }
}

private val executorReportsNumber = CommandContractCase(
    "executesResult reports the number of its executor",
    setOf(CommandContractFeature.RESULTS),
) {
    started(
        command("contract-double") {
            val amount = argument("amount", integer())

            executesResult { amount() * 2 }
        },
    )

    expectEquals(42, newSender().run("contract-double 21"), "the result of the command")
}

private val executionsKeepValues = CommandContractCase(
    "each execution reads its own argument values",
) {
    val gate = CompletableDeferred<Unit>()
    val recorder = Recorder()
    started(
        command("contract-echo") {
            val text = argument("text", word())

            executes {
                gate.await()
                recorder.record("$input: ${text()}")
            }
        },
    )

    newSender().run("contract-echo first")
    newSender().run("contract-echo second")
    gate.complete(Unit)

    await("both executions to finish") { recorder.values.size == 2 }
    expectEquals(
        setOf("contract-echo first: first", "contract-echo second: second"),
        recorder.values.toSet(),
        "the values of two executions at once",
    )
}

private val executorKeepsThread = CommandContractCase(
    "an executor starts and resumes on the thread that owns its sender",
    setOf(CommandContractFeature.OWNING_THREADS),
) {
    val gate = CompletableDeferred<Unit>()
    val recorder = Recorder()
    val player = newSender()
    started(
        command("contract-thread") {
            executes {
                recorder.record(player.isOwnedByCurrentThread())
                gate.await()
                recorder.record(player.isOwnedByCurrentThread())
            }
        },
    )

    player.run("contract-thread")
    player.runFromAnotherThread("contract-thread")
    await("both executors to start") { recorder.values.size == 2 }
    gate.complete(Unit)

    await("both executors to finish") { recorder.values.size == 4 }
    expectEquals(List(4) { true }, recorder.values, "whether the sender's thread ran the executor")
}

private val replyReachesCaller = CommandContractCase(
    "a reply reaches whoever ran the line, before and after a suspension, without a second text",
) {
    val recorder = Recorder()
    val created = Component.text("Warp created.", NamedTextColor.GOLD)
    started(
        command("contract-reply") {
            literal("now") {
                executes { sendReply(created) }
            }
            literal("later") {
                executes {
                    yield()
                    sendReply(created) {
                        recorder.record("a text for the sender")

                        Component.text("A warp was created.")
                    }
                }
            }
        },
    )
    val player = newSender()

    for (line in listOf("contract-reply now", "contract-reply later")) {
        val before = player.messages.size
        player.run(line)

        await("the reply of '$line'") { player.messages.size > before }
        expectEquals(listOf(created), player.messages.drop(before), "the reply of '$line'")
    }
    expectEquals(emptyList(), recorder.values, "the texts built for the sender")
}

private val failureKeepsFormatting = CommandContractCase(
    "a failure reaches the sender with its formatting, before and after a suspension",
) {
    val recorder = Recorder()
    val closed = Component.text(CLOSED, NamedTextColor.GOLD)
    started(
        command("contract-closed") {
            literal("now") {
                executes { fail(closed) }
            }
            literal("later") {
                executes {
                    yield()
                    fail(closed)
                }
            }
            literal("parsed") {
                val closedShop = word().parse { name ->
                    if (name.isNotEmpty()) fail(closed)

                    name
                }

                argument("shop", closedShop) { shop -> executes { recorder.record(shop()) } }
            }
        },
    )
    val player = newSender()

    for (line in listOf("contract-closed now", "contract-closed later")) {
        expectFormatted(expectRefused(player, recorder, line), CLOSED, NamedTextColor.GOLD)
    }
    expectFormatted(
        expectRefused(player, recorder, "contract-closed parsed bakery"),
        CLOSED,
        NamedTextColor.GOLD,
    )
}

private val resultFailureReachesCaller = CommandContractCase(
    "a failure of executesResult fails the line and keeps its formatting",
    setOf(CommandContractFeature.RESULTS),
) {
    val closed = Component.text(CLOSED, NamedTextColor.GOLD)
    started(
        command("contract-stock") {
            executesResult { fail(closed) }
        },
    )
    val player = newSender()

    expectEquals(null, player.run("contract-stock"), "the result of a failed line")

    await("the failure") { player.messages.isNotEmpty() }
    expectFormatted(player.messages, CLOSED, NamedTextColor.GOLD)
}

private val exceptionReachesSender = CommandContractCase(
    "an exception of the command's own reaches the sender as a failed command",
) {
    val recorder = Recorder()
    started(
        command("contract-crash") {
            executes { error("The executor of this case fails.") }
        },
    )

    expectTranslated(expectRefused(newSender(), recorder, "contract-crash"), "command.failed")
}

internal val executionCases: List<CommandContractCase> = listOf(
    executorReadsContext,
    executorSuspends,
    executorReportsNumber,
    executionsKeepValues,
    executorKeepsThread,
    replyReachesCaller,
    failureKeepsFormatting,
    resultFailureReachesCaller,
    exceptionReachesSender,
)
