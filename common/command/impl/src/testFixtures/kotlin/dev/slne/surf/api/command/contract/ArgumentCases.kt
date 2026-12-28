package dev.slne.surf.api.command.contract

import dev.slne.surf.api.command.*
import dev.slne.surf.api.command.argument.*
import dev.slne.surf.api.core.command.offlinePlayer
import kotlinx.coroutines.yield
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.minimessage.MiniMessage
import java.util.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

private const val SAMPLE_UUID = "123e4567-e89b-12d3-a456-426614174000"

private enum class ContractMode { SURVIVAL, CREATIVE }

private val primitiveArguments = CommandContractCase(
    "boolean and number arguments read their bounds and refuse what lies outside",
) {
    val recorder = Recorder()
    started(
        command("contract-number") {
            literal("flag") {
                argument("value", boolean()) { value -> executes { recorder.record(value()) } }
            }
            literal("int") {
                argument("value", integer(min = -5, max = 5)) { value ->
                    executes { recorder.record(value()) }
                }
            }
            literal("long") {
                argument("value", long(min = 0, max = 10_000_000_000)) { value ->
                    executes { recorder.record(value()) }
                }
            }
            literal("float") {
                argument("value", float(min = -1.5f, max = 1.5f)) { value ->
                    executes { recorder.record(value()) }
                }
            }
            literal("double") {
                argument("value", double(min = 0.0, max = 100.0)) { value ->
                    executes { recorder.record(value()) }
                }
            }
        },
    )
    val player = newSender()

    val accepted = listOf(
        "flag true" to true,
        "int -5" to -5,
        "int 5" to 5,
        "long 10000000000" to 10_000_000_000,
        "float -1.5" to -1.5f,
        "double 100" to 100.0,
    )
    for ((line, value) in accepted) {
        expectValue(player, recorder, "contract-number $line", value)
    }

    val refused = listOf("flag yes", "int -6", "int 6", "long -1", "float 1.6", "double 100.5")
    for (line in refused) {
        expectRefused(player, recorder, "contract-number $line")
    }
}

private val textArguments = CommandContractCase(
    "a word, a quoted string and a greedy string read their share of the line",
) {
    val recorder = Recorder()
    started(
        command("contract-text") {
            literal("word") {
                argument("value", word()) { value -> executes { recorder.record(value()) } }
            }
            literal("string") {
                argument("value", string()) { value -> executes { recorder.record(value()) } }
            }
            literal("greedy") {
                argument("value", greedyString()) { value -> executes { recorder.record(value()) } }
            }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-text word a_b-1.+", "a_b-1.+")
    expectValue(player, recorder, "contract-text string \"two words\"", "two words")
    expectValue(player, recorder, "contract-text greedy a \"b\" c:d", "a \"b\" c:d")
    expectRefused(player, recorder, "contract-text word two words")
    expectRefused(player, recorder, "contract-text word a:b")
}

private val choiceArguments = CommandContractCase(
    "choice and enum read their words, ignoring case",
) {
    val recorder = Recorder()
    started(
        command("contract-mode") {
            literal("switch") {
                argument("value", choice("on", "off")) { value ->
                    executes { recorder.record(value()) }
                }
            }
            literal("game") {
                argument("value", enum<ContractMode>()) { value ->
                    executes { recorder.record(value()) }
                }
            }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-mode switch ON", "on")
    expectValue(player, recorder, "contract-mode game Creative", ContractMode.CREATIVE)
    expectTranslated(
        expectRefused(player, recorder, "contract-mode switch maybe"),
        "argument.enum.invalid",
        argument = "maybe",
    )
}

private val choiceSuggestions = CommandContractCase(
    "choice and enum suggest their words, ignoring case",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    started(
        command("contract-pick") {
            literal("switch") {
                argument("value", choice("on", "off")) { executes { } }
            }
            literal("game") {
                argument("value", enum<ContractMode>()) { executes { } }
            }
        },
    )
    val player = newSender()

    expectEquals(
        listOf("contract-pick switch off", "contract-pick switch on"),
        completions(player, "contract-pick switch O"),
        "the words of a choice",
    )
    expectEquals(
        listOf("contract-pick game creative", "contract-pick game survival"),
        completions(player, "contract-pick game "),
        "the words of an enum",
    )
}

private val listArguments = CommandContractCase("a list reads and checks each of its elements") {
    val recorder = Recorder()
    started(
        command("contract-many") {
            literal("numbers") {
                argument("values", list(integer(min = 0, max = 9))) { values ->
                    executes { recorder.record(values()) }
                }
            }
            literal("texts") {
                argument("values", list(string())) { values ->
                    executes { recorder.record(values()) }
                }
            }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-many numbers 1,2, 3", listOf(1, 2, 3))
    expectValue(player, recorder, "contract-many texts \"a,b\",c", listOf("a,b", "c"))
    expectRefused(player, recorder, "contract-many numbers 1,,2")
    expectRefused(player, recorder, "contract-many numbers 1,10")
}

private val listSuggestions = CommandContractCase(
    "a list suggests for its last element",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    started(
        command("contract-paint") {
            argument("colors", list(choice("red", "green"))) { executes { } }
        },
    )

    expectEquals(
        listOf("contract-paint red,green"),
        completions(newSender(), "contract-paint red,g"),
        "the suggestions for the last element",
    )
}

private val rangeArguments = CommandContractCase(
    "ranges read vanilla's syntax and refuse swapped bounds",
) {
    val recorder = Recorder()
    started(
        command("contract-range") {
            literal("int") {
                argument("value", integerRange()) { value -> executes { recorder.record(value()) } }
            }
            literal("double") {
                argument("value", doubleRange()) { value -> executes { recorder.record(value()) } }
            }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-range int 1..5", 1..5)
    expectValue(player, recorder, "contract-range int ..5", Int.MIN_VALUE..5)
    expectValue(player, recorder, "contract-range int 3", 3..3)
    expectValue(player, recorder, "contract-range double 0.5..", 0.5..Double.MAX_VALUE)
    expectTranslated(
        expectRefused(player, recorder, "contract-range int 5..1"),
        "argument.range.swapped",
    )
    expectTranslated(
        expectRefused(player, recorder, "contract-range double .."),
        "argument.range.empty",
    )
}

private val durationArgument = CommandContractCase("a duration reads amounts with units") {
    val recorder = Recorder()
    started(
        command("contract-duration") {
            argument("value", duration()) { value -> executes { recorder.record(value()) } }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-duration 1d12h", 36.hours)
    expectValue(player, recorder, "contract-duration 90M", 90.minutes)
    expectTranslated(
        expectRefused(player, recorder, "contract-duration 1h1d"),
        "argument.enum.invalid",
        argument = "1h1d",
    )
}

private val durationSuggestions = CommandContractCase(
    "a duration suggests the units after a number",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    started(
        command("contract-timer") {
            argument("value", duration()) { executes { } }
        },
    )

    expectEquals(
        listOf("d", "h", "m", "s", "w").map { unit -> "contract-timer 5$unit" },
        completions(newSender(), "contract-timer 5"),
        "the units after a number",
    )
}

private val uuidArgument = CommandContractCase("a UUID is read in its dashed form") {
    val recorder = Recorder()
    started(
        command("contract-uuid") {
            argument("value", uuid()) { value -> executes { recorder.record(value()) } }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-uuid $SAMPLE_UUID", UUID.fromString(SAMPLE_UUID))
    expectTranslated(
        expectRefused(player, recorder, "contract-uuid 1-2-3-4-5"),
        "argument.uuid.invalid",
    )
}

private val miniMessageArgument = CommandContractCase(
    "a MiniMessage argument reads a component and refuses what its parser refuses",
) {
    val recorder = Recorder()
    val strict = MiniMessage.builder()
        .strict(true)
        .build()
    started(
        command("contract-styled") {
            literal("any") {
                argument("value", miniMessage(greedy = true)) { value ->
                    executes {
                        val text = value() as TextComponent

                        recorder.record(text.content() to text.color())
                    }
                }
            }
            literal("strict") {
                argument("value", miniMessage(greedy = true, parser = strict)) { value ->
                    executes { recorder.record(value()) }
                }
            }
        },
    )
    val player = newSender()

    expectValue(
        player,
        recorder,
        "contract-styled any <gold>Hi there",
        "Hi there" to NamedTextColor.GOLD,
    )
    expectTranslated(
        expectRefused(player, recorder, "contract-styled strict <gold>Hi there"),
        "argument.component.invalid",
    )
}

private val offlinePlayerArgument = CommandContractCase(
    "offlinePlayer reads a known player by name and UUID",
    setOf(CommandContractFeature.OFFLINE_PLAYERS),
) {
    val known = knownPlayer
    val recorder = Recorder()
    started(
        command("contract-profile") {
            argument("target", offlinePlayer()) { target -> executes { recorder.record(target()) } }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-profile ${known.name}", known.uuid)
    expectValue(player, recorder, "contract-profile ${known.name.uppercase()}", known.uuid)
    expectValue(player, recorder, "contract-profile ${known.uuid}", known.uuid)
    expectTranslated(
        expectRefused(player, recorder, "contract-profile no-such-player"),
        "argument.player.unknown",
    )
}

private val offlinePlayerSuggestions = CommandContractCase(
    "offlinePlayer suggests a known player",
    setOf(CommandContractFeature.OFFLINE_PLAYERS, CommandContractFeature.SUGGESTIONS),
) {
    val known = knownPlayer
    started(
        command("contract-seen") {
            argument("target", offlinePlayer()) { executes { } }
        },
    )

    expect("contract-seen ${known.name}" in completions(newSender(), "contract-seen ")) {
        "The known player ${known.name} is not suggested."
    }
}

private val customArgument = CommandContractCase(
    "a custom argument parses with suspension when the command runs and fails on its own",
) {
    val recorder = Recorder()
    val parses = AtomicInteger()
    val shop = word().parse { name ->
        parses.incrementAndGet()
        yield()
        if (name != "bakery") {
            fail(Component.text("There is no such shop.", NamedTextColor.GOLD))
        }

        "the $name"
    }
    started(
        command("contract-shop") {
            argument("shop", shop) { value -> executes { recorder.record(value()) } }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-shop bakery", "the bakery")
    expectEquals(1, parses.get(), "the parses of one run")

    expectFormatted(
        expectRefused(player, recorder, "contract-shop butcher"),
        "There is no such shop.",
        NamedTextColor.GOLD,
    )
}

private val customArgumentTyped = CommandContractCase(
    "a custom argument suggests its values without running its parser",
    setOf(CommandContractFeature.SUGGESTIONS),
) {
    val parses = AtomicInteger()
    val market = word().parse(format = { name: String -> name }) { name ->
        parses.incrementAndGet()

        name
    }
    started(
        command("contract-market") {
            argument("market", market.suggestsValues { listOf("bakery") }) { executes { } }
        },
    )

    expectEquals(
        listOf("contract-market bakery"),
        completions(newSender(), "contract-market b"),
        "the suggestions of the custom argument",
    )
    expectEquals(0, parses.get(), "the parses while the sender types")
}

private val mappedArguments = CommandContractCase(
    "an argument is mapped and filtered, and reads an earlier argument",
) {
    val recorder = Recorder()
    val length = word()
        .map { text -> text.length }
        .filter { length -> length <= 3 }
    started(
        command("contract-mapped") {
            val size = argument("size", length)
            val shop = argument("shop", word())
            val entry = argument("entry", word().map { name -> "${shop()}/$name" })

            executes { recorder.record(listOf(size(), entry())) }
        },
    )
    val player = newSender()

    expectValue(player, recorder, "contract-mapped ab bakery bread", listOf(2, "bakery/bread"))
    expectTranslated(
        expectRefused(player, recorder, "contract-mapped abcd bakery bread"),
        "argument.enum.invalid",
        argument = "abcd",
    )
}

private val optionalArguments = CommandContractCase(
    "optional arguments and defaults share one executor",
) {
    val recorder = Recorder()
    started(
        command("contract-give") {
            val item = argument("item", word())
            val amount = argument("amount", integer().default(1))
            val box = argument("box", word().orElse { "${item()}-box" })
            val note = argument("note", word().optional())

            executes { recorder.record(listOf(item(), amount(), box(), note())) }
        },
    )
    val player = newSender()

    val expected = listOf(
        "bread" to listOf("bread", 1, "bread-box", null),
        "bread 3" to listOf("bread", 3, "bread-box", null),
        "bread 3 bag" to listOf("bread", 3, "bag", null),
        "bread 3 bag gift" to listOf("bread", 3, "bag", "gift"),
    )
    for ((line, values) in expected) {
        expectValue(player, recorder, "contract-give $line", values)
    }
}

internal val argumentCases: List<CommandContractCase> = listOf(
    primitiveArguments,
    textArguments,
    choiceArguments,
    choiceSuggestions,
    listArguments,
    listSuggestions,
    rangeArguments,
    durationArgument,
    durationSuggestions,
    uuidArgument,
    miniMessageArgument,
    offlinePlayerArgument,
    offlinePlayerSuggestions,
    customArgument,
    customArgumentTyped,
    mappedArguments,
    optionalArguments,
)
