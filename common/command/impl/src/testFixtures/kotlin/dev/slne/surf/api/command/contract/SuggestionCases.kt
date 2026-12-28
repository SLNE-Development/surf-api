package dev.slne.surf.api.command.contract

import com.mojang.brigadier.arguments.StringArgumentType
import dev.slne.surf.api.command.*
import dev.slne.surf.api.command.argument.*
import kotlinx.coroutines.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.minutes

private enum class ContractColor { RED }

private val filteredSuggestions = CommandContractCase(
    "static, computed and suspending suggestions are filtered by the typed input",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val gate = CompletableDeferred<Unit>()
    started(
        command("contract-find") {
            literal("static") {
                val places = word().suggests { listOf("spawn", "shop", "home") }

                argument("value", places) { executes { } }
            }
            literal("computed") {
                argument("kind", word()) { kind ->
                    val derived = word().suggests { listOf("${kind()}-one") }

                    argument("value", derived) { executes { } }
                }
            }
            literal("suspending") {
                val late = word().suggests {
                    gate.await()
                    listOf("later")
                }

                argument("value", late) { executes { } }
            }
        },
    )
    val player = newSender()

    expectEquals(
        listOf("contract-find static shop", "contract-find static spawn"),
        completions(player, "contract-find static S"),
        "the static suggestions",
    )
    expectEquals(
        listOf("contract-find computed red red-one"),
        completions(player, "contract-find computed red "),
        "the computed suggestions",
    )

    val request = player.suggest("contract-find suspending ")
    expect(!request.isDone) { "The suggestions did not wait for the provider." }
    gate.complete(Unit)

    expectEquals(
        listOf("contract-find suspending later"),
        resultOf(request).map { suggestion -> suggestion.completion },
        "the suspending suggestions",
    )
}

private val replacedSuggestions = CommandContractCase(
    "suggestions replace or add to those of the argument type",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    started(
        command("contract-toggle") {
            literal("replaced") {
                argument("value", boolean().suggests { listOf("true") }) { executes { } }
            }
            literal("added") {
                argument("value", boolean().alsoSuggests { suggest("maybe") }) { executes { } }
            }
        },
    )
    val player = newSender()

    expectEquals(
        listOf("contract-toggle replaced true"),
        completions(player, "contract-toggle replaced "),
        "the replaced suggestions",
    )
    expectEquals(
        listOf("false", "maybe", "true").map { value -> "contract-toggle added $value" },
        completions(player, "contract-toggle added "),
        "the added suggestions",
    )
}

private val tooltipKeepsFormatting = CommandContractCase(
    "a suggestion carries its tooltip with its formatting",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val place = word().suggestsWith {
        suggest("spawn", tooltip = Component.text("The spawn", NamedTextColor.GOLD))
    }
    started(
        command("contract-hint") {
            argument("place", place) { executes { } }
        },
    )

    val suggestion = resultOf(newSender().suggest("contract-hint ")).single()

    expectFormatted(listOfNotNull(suggestion.tooltip), "The spawn", NamedTextColor.GOLD)
}

private val offsetSuggestion = CommandContractCase(
    "a suggestion at an offset replaces the input from there",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val order = greedyString().suggestsWith {
        if (input.startsWith("buy ")) {
            suggest("bread", offset = 4)
        }
    }
    started(
        command("contract-order") {
            argument("order", order) { executes { } }
        },
    )

    expectEquals(
        listOf("contract-order buy bread"),
        completions(newSender(), "contract-order buy br"),
        "the suggestion at the offset",
    )
}

private val writtenValues = CommandContractCase(
    "suggested values are written as the argument writes them",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val color = enum<ContractColor> { entry -> "color-${entry.name.lowercase()}" }
    started(
        command("contract-written") {
            literal("duration") {
                val time = duration().suggestsValues { listOf(90.minutes) }

                argument("value", time) { executes { } }
            }
            literal("color") {
                val colors = color.suggestsValues { listOf(ContractColor.RED) }

                argument("value", colors) { executes { } }
            }
        },
    )
    val player = newSender()

    expectEquals(
        listOf("contract-written duration 1h30m"),
        completions(player, "contract-written duration "),
        "the written duration",
    )
    expectEquals(
        listOf("contract-written color color-red"),
        completions(player, "contract-written color "),
        "the written enum entry",
    )
}

private val siblingsContribute = CommandContractCase(
    "slow providers of sibling arguments all contribute",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val gate = CompletableDeferred<Unit>()
    val asked = AtomicInteger()
    val name = word().suggests {
        asked.incrementAndGet()
        gate.await()
        listOf("north")
    }
    val number = integer().alsoSuggests {
        asked.incrementAndGet()
        gate.await()
        suggest("7")
    }
    started(
        command("contract-siblings") {
            argument("name", name) { executes { } }
            argument("number", number) { executes { } }
        },
    )

    val request = newSender().suggest("contract-siblings ")
    await("both providers to start") { asked.get() == 2 }
    gate.complete(Unit)

    expectEquals(
        setOf("contract-siblings 7", "contract-siblings north"),
        resultOf(request).mapTo(HashSet()) { suggestion -> suggestion.completion },
        "the suggestions of both siblings",
    )
}

private val refusedSibling = CommandContractCase(
    "a sibling that refuses the sender suggests nothing and runs no provider",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val recorder = Recorder()
    val id = integer().alsoSuggests {
        recorder.record("asked")
        suggest("42")
    }
    started(
        command("contract-hidden") {
            argument("name", word().suggests { listOf("open") }) { executes { } }
            argument("id", id) {
                requires { false }

                executes { }
            }
            argument("flag", boolean()) {
                requires { false }

                executes { }
            }
            literal("admin") {
                requires { false }

                executes { }
            }
        },
    )

    expectEquals(
        listOf("contract-hidden open"),
        completions(newSender(), "contract-hidden "),
        "the suggestions beside refused siblings",
    )
    expectEquals(emptyList(), recorder.values, "the providers of refused siblings")
}

private val newInputCancels = CommandContractCase(
    "a new input cancels the previous request of its sender only",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val release = CompletableDeferred<Unit>()
    val asked = Recorder()
    val cancelled = Recorder()
    val term = word().suggests {
        asked.record(input)
        try {
            release.await()
        } catch (cancellation: CancellationException) {
            cancelled.record(input)
            throw cancellation
        }

        listOf("$input-found")
    }
    started(
        command("contract-search") {
            argument("term", term) {
                argument("filter", word().suggests { listOf("newest") }) { executes { } }
            }
        },
    )
    val player = newSender()
    val other = newSender()

    val stale = player.suggest("contract-search a")
    val unrelated = other.suggest("contract-search x")
    await("both providers to start") { asked.values.size == 2 }
    val replaced = player.suggest("contract-search ab")

    await("the request for the same argument to be cancelled") { "a" in cancelled.values }
    expectEquals(emptyList(), resultOf(stale), "the request that the same argument superseded")
    await("the next provider to start") { "ab" in asked.values }
    val next = player.suggest("contract-search ab ")

    await("the request for an earlier argument to be cancelled") { "ab" in cancelled.values }
    expectEquals(emptyList(), resultOf(replaced), "the request that the next argument superseded")
    expectEquals(
        listOf("contract-search ab newest"),
        resultOf(next).map { suggestion -> suggestion.completion },
        "the new request",
    )

    release.complete(Unit)

    expectEquals(
        listOf("contract-search x-found"),
        resultOf(unrelated).map { suggestion -> suggestion.completion },
        "the request of another sender",
    )
    expectEquals(listOf("a", "ab"), cancelled.values, "the cancelled providers")
}

private val disconnectCancels = CommandContractCase(
    "a sender who leaves cancels its requests",
    setOf(CommandContractFeature.DISCONNECT, CommandContractFeature.SUGGESTIONS),
) {
    val asked = Recorder()
    val cancelled = Recorder()
    val term = word().suggests {
        asked.record(input)
        try {
            awaitCancellation()
        } finally {
            cancelled.record(input)
        }
    }
    started(
        command("contract-leave") {
            argument("term", term) { executes { } }
        },
    )
    val player = newSender()

    player.suggest("contract-leave a")
    await("the provider to start") { "a" in asked.values }
    player.disconnect()

    await("the provider to be cancelled") { "a" in cancelled.values }
}

private val parallelReads = CommandContractCase(
    "two reads of earlier arguments at once give their values and parse once",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val gate = CompletableDeferred<Unit>()
    val parses = AtomicInteger()
    val parsed = word().parse { text ->
        parses.incrementAndGet()
        gate.await()

        "$text!"
    }
    started(
        command("contract-pair") {
            val first = argument("first", parsed)
            val second = argument("second", word().map { text -> "$text?" })
            val both = word().suggests {
                coroutineScope {
                    val later = async(start = CoroutineStart.UNDISPATCHED) { second() }
                    val earlier = async(start = CoroutineStart.UNDISPATCHED) { first() }
                    gate.complete(Unit)

                    listOf("${earlier.await()}${later.await()}")
                }
            }
            argument("both", both)

            executes { }
        },
    )

    expectEquals(
        listOf("contract-pair x y x!y?"),
        completions(newSender(), "contract-pair x y "),
        "the values of two parallel reads",
    )
    expectEquals(1, parses.get(), "the parses of the argument read twice")
}

private val executorArgument = CommandContractCase(
    "a provider cannot read an argument that needs the executor",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val needsExecutor = nativeArgument(
        "brigadier:string",
        needsExecutor = true,
        type = { StringArgumentType.word() },
    )
    started(
        command("contract-target") {
            literal("plain") {
                val amount = argument("amount", integer())
                argument("target", needsExecutor)
                argument("item", word().suggests { listOf("item-${amount()}") })

                executes { }
            }
            literal("bound") {
                val target = argument("target", needsExecutor)
                argument("item", word().suggests { listOf("item-${target()}") })

                executes { }
            }
        },
    )
    val player = newSender()

    expectEquals(
        listOf("contract-target plain 5 alex item-5"),
        completions(player, "contract-target plain 5 alex "),
        "the suggestions that read an argument without the executor",
    )
    expectEquals(
        emptyList(),
        completions(player, "contract-target bound alex "),
        "the suggestions that read an argument with the executor",
    )
}

private val failingProvider = CommandContractCase(
    "a failure in a provider or in an argument it reads suggests nothing",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val failure = Component.text("There is nothing to suggest.")
    val direct = word().suggests { fail(failure) }
    val unknown = word().map { name ->
        if (name != "known") fail(failure)

        name
    }
    started(
        command("contract-quiet") {
            literal("direct") {
                argument("value", direct) { executes { } }
                literal("help") { executes { } }
            }
            literal("earlier") {
                val name = argument("name", unknown)
                argument("value", word().suggests { listOf("of-${name()}") })

                executes { }
            }
        },
    )
    val player = newSender()

    expectEquals(
        listOf("contract-quiet direct help"),
        completions(player, "contract-quiet direct "),
        "the suggestions beside a failing provider",
    )
    expectEquals(
        emptyList(),
        completions(player, "contract-quiet earlier other "),
        "the suggestions after a failing argument",
    )
    expectEquals(emptyList(), player.messages, "the messages of the failures")
}

internal val suggestionCases: List<CommandContractCase> = listOf(
    filteredSuggestions,
    replacedSuggestions,
    tooltipKeepsFormatting,
    offsetSuggestion,
    writtenValues,
    siblingsContribute,
    refusedSibling,
    newInputCancels,
    disconnectCancels,
    parallelReads,
    executorArgument,
    failingProvider,
)
