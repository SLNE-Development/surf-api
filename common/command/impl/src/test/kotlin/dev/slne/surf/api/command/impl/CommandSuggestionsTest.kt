package dev.slne.surf.api.command.impl

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.builder.RequiredArgumentBuilder
import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.*
import dev.slne.surf.api.command.argument.boolean
import dev.slne.surf.api.command.argument.greedyString
import dev.slne.surf.api.command.argument.integer
import dev.slne.surf.api.command.argument.word
import kotlinx.coroutines.*
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import org.junit.jupiter.api.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds

private const val EVENT_TIMEOUT_SECONDS = 30L
private const val PARALLEL_SUGGESTIONS = 1_000

class CommandSuggestionsTest {

    private val events = LinkedBlockingQueue<String>()

    @Test
    fun `slow sibling providers both contribute`() {
        val gate = CompletableDeferred<Unit>()
        val command = RunnableCommand(
            command("tp") {
                val home = word().suggestsWith {
                    gate.await()
                    suggest("home")
                }
                val count = integer().suggestsWith {
                    gate.await()
                    suggest("1")
                }

                argument("home", home) { executes { } }
                argument("count", count) { executes { } }
            },
        )

        val request = command.suggest("tp ")
        assertFalse(request.isDone)
        gate.complete(Unit)

        assertEquals(listOf("1", "home"), textsOf(request))
    }

    @Test
    fun `a new input cancels the previous request, which completes with no entries`() {
        val command = RunnableCommand(
            command("warp") {
                argument("name", held()) { executes { } }
                argument("amount", integer().suggestsWith { holdUntilCancelled() }) { executes { } }
            },
        )
        val source = sourceWith()

        val first = command.suggest("warp a", source)
        assertEquals(listOf("started a", "started a"), nextEvents(2))
        val second = command.suggest("warp ab", source)

        assertEquals(emptyList(), textsOf(first))
        assertEquals(
            listOf("cancelled a", "cancelled a", "started ab", "started ab"),
            nextEvents(4).sorted(),
        )
        assertFalse(second.isDone)
        command.scope.cancel()
    }

    @Test
    fun `a new input that reaches only a native argument cancels the previous request`() {
        val command = RunnableCommand(
            command("warp") {
                argument("name", held()) { argument("amount", integer()) { executes { } } }
            },
        )
        val source = sourceWith()

        val first = command.suggest("warp a", source)
        assertEquals("started a", nextEvent())
        command.suggest("warp a ", source)

        assertEquals(emptyList(), textsOf(first))
        assertEquals("cancelled a", nextEvent())
    }

    @Test
    fun `a new input that reaches only a literal cancels the previous request`() {
        val command = RunnableCommand(
            command("warp") {
                argument("name", held()) { literal("now") { executes { } } }
                literal("help") { executes { } }
            },
        )
        val source = sourceWith()

        val first = command.suggest("warp a", source)
        assertEquals("started a", nextEvent())
        assertFalse(first.isDone)
        command.suggest("warp a ", source)

        assertEquals(emptyList(), textsOf(first))
        assertEquals("cancelled a", nextEvent())
    }

    @Test
    fun `cancelling the future stops the provider`() {
        val command = RunnableCommand(command("warp") { argument("name", held()) { executes { } } })

        val request = command.suggestAtNode("warp a")
        assertEquals("started a", nextEvent())
        request.cancel(true)

        assertEquals("cancelled a", nextEvent())
    }

    @Test
    fun `two source objects of one sender count as the same sender`() {
        val command = RunnableCommand(command("warp") { argument("name", held()) { executes { } } })
        val sender = TestSender()

        val first = command.suggest("warp a", TestSource(sender))
        val other = command.suggest("warp x", sourceWith())
        command.suggest("warp ab", TestSource(sender))

        assertEquals(emptyList(), textsOf(first))
        assertFalse(other.isDone)
        command.scope.cancel()
    }

    @Test
    fun `a repeated request replaces the previous one`() {
        val command = RunnableCommand(command("warp") { argument("name", held()) { executes { } } })
        val source = sourceWith()

        val first = command.suggest("warp a", source)
        val second = command.suggest("warp a", source)

        assertEquals(emptyList(), textsOf(first))
        assertFalse(second.isDone)
        command.scope.cancel()
    }

    @Test
    fun `a disconnect cancels the requests of its sender`() {
        val command = RunnableCommand(command("warp") { argument("name", held()) { executes { } } })
        val source = sourceWith()

        val request = command.suggest("warp a", source)
        assertEquals("started a", nextEvent())
        command.requests.cancelAll(source.sender)

        assertEquals(emptyList(), textsOf(request))
        assertEquals("cancelled a", nextEvent())
    }

    @Test
    fun `a cancelled owner scope ends its requests with no entries and no log`() {
        val command = RunnableCommand(command("warp") { argument("name", held()) { executes { } } })

        val logged = CapturedLog.during {
            val running = command.suggest("warp a")
            assertEquals("started a", nextEvent())
            command.scope.cancel()

            assertEquals(emptyList(), textsOf(running))
            assertEquals(emptyList(), command.suggestions("warp b"))
        }

        assertEquals(emptyList(), logged)
    }

    @Test
    fun `a provider that ends after its owner scope was cancelled suggests nothing`() {
        lateinit var command: RunnableCommand
        command = RunnableCommand(
            command("warp") {
                val name = word().suggestsWith {
                    command.scope.cancel()
                    suggest("late")
                }
                argument("name", name) { executes { } }
            },
        )

        assertEquals(emptyList(), command.suggestions("warp "))
    }

    @Test
    fun `two parallel reads of one earlier argument run its parser once`() {
        val parses = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val command = RunnableCommand(
            command("give") {
                val item = argument(
                    "item",
                    word().parse { text ->
                        parses.incrementAndGet()
                        gate.await()
                        text
                    },
                )
                argument(
                    "count",
                    word().suggestsWith {
                        coroutineScope {
                            val first = async(start = CoroutineStart.UNDISPATCHED) { item() }
                            val second = async(start = CoroutineStart.UNDISPATCHED) { item() }
                            gate.complete(Unit)
                            suggest("${first.await()}-${second.await()}")
                        }
                    },
                )

                executes { }
            },
        )

        assertEquals(listOf("stone-stone"), command.suggestions("give stone "))
        assertEquals(1, parses.get())
    }

    @Test
    fun `two reads of an earlier argument that fails run its parser once`() {
        val parses = AtomicInteger()
        val failures = AtomicInteger()
        val command = RunnableCommand(
            command("give") {
                val item = argument(
                    "item",
                    word().parse<_, _, String> {
                        parses.incrementAndGet()
                        fail(Component.text("No."))
                    },
                )
                argument(
                    "count",
                    word().suggestsWith {
                        repeat(2) {
                            if (runCatching { item() }.isFailure) {
                                failures.incrementAndGet()
                            }
                        }
                    },
                )

                executes { }
            },
        )

        command.suggestions("give stone ")

        assertEquals(2, failures.get())
        assertEquals(1, parses.get())
    }

    @Test
    fun `an earlier argument resolves with the arguments before it`() {
        val command = RunnableCommand(
            command("warp") {
                val world = argument("world", word())
                val home = argument("home", word().map { "${world()}/$argumentInput" })
                argument("name", word().suggestsWith { suggest(home()) })

                executes { }
            },
        )

        assertEquals(listOf("nether/base"), command.suggestions("warp nether base "))
    }

    @Test
    fun `a redirect before the command does not hide earlier arguments`() {
        val command = RunnableCommand(
            command("warp") {
                val world = argument("world", word())
                argument("name", word().suggestsWith { suggest(world()) })

                executes { }
            },
        )
        val dispatcher = command.dispatcher
        val warp = dispatcher.root.getChild("warp")
        dispatcher.register(LiteralArgumentBuilder.literal<TestSource>("w").redirect(warp))
        val name = RequiredArgumentBuilder
            .argument<TestSource, String>("name", StringArgumentType.word())
            .redirect(dispatcher.root)
        dispatcher.register(LiteralArgumentBuilder.literal<TestSource>("as").then(name))

        assertEquals(listOf("nether"), command.suggestions("w nether "))
        assertEquals(listOf("end"), command.suggestions("as bob warp end "))
    }

    @Test
    fun `a sender without permission triggers no provider`() {
        val runs = AtomicInteger()
        val counted = word().suggestsWith {
            runs.incrementAndGet()
            suggest("hub")
        }
        val command = RunnableCommand(
            command("warp") {
                literal("set") {
                    permission("warp.set")
                    argument("name", counted) { executes { } }
                }
                argument("target", counted.requiresPermission("warp.other")) { executes { } }
            },
        )

        assertEquals(emptyList(), command.suggestions("warp "))
        assertEquals(emptyList(), command.suggestions("warp set "))
        assertEquals(0, runs.get())

        val source = sourceWith("warp.set", "warp.other")
        assertEquals(listOf("hub"), command.suggestions("warp set ", source))
        assertEquals(1, runs.get())
    }

    @Test
    fun `a copy of an argument node keeps the guard of its suggestions`() {
        val runs = AtomicInteger()
        val counted = word().suggestsWith {
            runs.incrementAndGet()
            suggest("hub")
        }
        val command = RunnableCommand(
            command("warp") {
                argument("name", counted.requiresPermission("warp.other")) { executes { } }
                argument("silent", boolean().requiresPermission("warp.silent")) { executes { } }
            },
        )
        val copies = dispatcherOf(command.dispatcher.root.children.map { node -> node.copied() })

        assertEquals(emptyList(), copies.suggestions("warp ", sourceWith()))
        assertEquals(0, runs.get())
        assertEquals(
            listOf("false", "hub", "true"),
            copies.suggestions("warp ", sourceWith("warp.other", "warp.silent")),
        )
    }

    @Test
    fun `reading an argument that needs the executor fails with its name`() {
        val targets = nativeArgument("test:targets", needsExecutor = true) {
            StringArgumentType.word()
        }
        val command = RunnableCommand(
            command("give") {
                val item = argument("item", word().filter { name -> name == "stone" })
                val who = argument("targets", targets.map { it })
                argument("count", word().suggestsWith { suggest(item()) })
                argument("slot", word().suggestsWith { suggest(who()) })

                executes { }
            },
        )

        assertEquals(listOf("stone"), command.suggestions("give stone all "))

        val logged = CapturedLog.during {
            assertEquals(emptyList(), command.suggestions("give dirt all 1 "))
        }

        val thrown = assertIs<IllegalStateException>(logged.single().thrown)
        assertEquals(
            "Argument <targets> needs the executor and cannot be read in a suggestion provider.",
            thrown.message,
        )
    }

    @Test
    fun `reading an argument that does not precede the suggested one fails`() {
        lateinit var own: CommandArgument<String>
        val command = RunnableCommand(
            command("echo") {
                own = argument("text", word().suggestsWith { suggest(own()) })

                executes { }
            },
        )

        val logged = CapturedLog.during { command.suggestions("echo ") }

        assertEquals(
            "Argument <text> does not precede the argument being suggested.",
            logged.single().thrown.message,
        )
    }

    @Test
    fun `tooltips and offsets reach brigadier`() {
        val command = RunnableCommand(
            command("say") {
                val text = greedyString().suggestsWith {
                    suggest("world", offset = 6)
                    suggest("hello wonder", tooltip = Component.text("Both words."))
                    suggest("goodbye")
                    suggest("there", offset = 6)
                }
                argument("text", text) { executes { } }
            },
        )

        val suggestions = suggestionsOf(command.suggest("say hello wo"))

        assertEquals(
            listOf("say hello wonder", "say hello world"),
            suggestions.map { suggestion -> suggestion.apply("say hello wo") },
        )
        val tooltip = assertIs<PlatformMessage>(suggestions.first().tooltip)
        assertEquals(Component.text("Both words."), tooltip.component)
        assertNull(suggestions.last().tooltip)
    }

    @Test
    fun `a provider replaces or adds to the suggestions of the type`() {
        val command = RunnableCommand(
            command("set") {
                literal("replace") {
                    argument("value", boolean().suggests { listOf("maybe") }) { executes { } }
                }
                literal("add") {
                    argument("value", boolean().alsoSuggests { suggest("maybe") }) { executes { } }
                }
            },
        )

        assertEquals(listOf("maybe"), command.suggestions("set replace "))
        assertEquals(listOf("false", "maybe", "true"), command.suggestions("set add "))
        assertEquals(listOf("true"), command.suggestions("set add t"))
    }

    @Test
    fun `suggestions added by parallel coroutines are all kept`() {
        val command = RunnableCommand(
            command("warp") {
                val name = word().suggestsWith {
                    coroutineScope {
                        repeat(PARALLEL_SUGGESTIONS) { index ->
                            launch { suggest("warp$index") }
                        }
                    }
                }
                argument("name", name) { executes { } }
            },
        )

        assertEquals(PARALLEL_SUGGESTIONS, command.suggestions("warp ").size)
    }

    @Test
    fun `fail in a provider or an earlier argument yields no entries and no log`() {
        val command = RunnableCommand(
            command("go") {
                literal("there") {
                    val world = argument("world", word().filter { name -> name == "nether" })
                    argument(
                        "name",
                        word().suggestsWith {
                            suggest("hub")
                            suggest(world())
                        },
                    )

                    executes { }
                }
                literal("away") {
                    val name = word().suggestsWith {
                        suggest("hub")
                        fail(Component.text("No."))
                    }
                    argument("name", name) { executes { } }
                }
            },
        )

        val logged = CapturedLog.during {
            assertEquals(emptyList(), command.suggestions("go there end "))
            assertEquals(emptyList(), command.suggestions("go away "))
        }

        assertEquals(emptyList(), logged)
        assertEquals(listOf("hub", "nether"), command.suggestions("go there nether "))
    }

    @Test
    fun `an exception of a provider is logged and leaves the siblings`() {
        val command = RunnableCommand(
            command("broken") {
                val name = word().suggestsWith {
                    suggest("a")
                    error("boom")
                }
                argument("name", name) { executes { } }
                argument("amount", integer().suggests { listOf("1") }) { executes { } }
            },
        )

        val logged = CapturedLog.during {
            assertEquals(listOf("1"), command.suggestions("broken "))
        }

        val event = logged.single()
        assertEquals("boom", event.thrown.message)
        assertEquals(
            "The suggestions of '/broken <name>' of Test failed for 'broken '.",
            event.message.formattedMessage.substringBefore(" [CONTEXT"),
        )
    }

    @Test
    fun `a timeout inside a provider is logged`() {
        val command = RunnableCommand(
            command("slow") {
                val name = word().suggestsWith {
                    withTimeout(1.milliseconds) { awaitCancellation() }
                }
                argument("name", name) { executes { } }
            },
        )

        val logged = CapturedLog.during {
            assertEquals(emptyList(), command.suggestions("slow "))
        }

        assertIs<TimeoutCancellationException>(logged.single().thrown)
    }

    /**
     * The node and its children as Paper rebuilds them for the types of Brigadier.
     */
    private fun CommandNode<TestSource>.copied(): CommandNode<TestSource> {
        val copy = createBuilder().build()
        for (child in children) {
            copy.addChild(child.copied())
        }

        return copy
    }

    private fun held(): CommandArgumentType<Audience, String> {
        return word().suggestsWith { holdUntilCancelled() }
    }

    private suspend fun SuggestionContext<*>.holdUntilCancelled() {
        events.add("started $input")
        try {
            awaitCancellation()
        } finally {
            events.add("cancelled $input")
        }
    }

    private fun nextEvent(): String {
        return checkNotNull(events.poll(EVENT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            "No provider event arrived."
        }
    }

    private fun nextEvents(count: Int): List<String> {
        return List(count) { nextEvent() }
    }
}
