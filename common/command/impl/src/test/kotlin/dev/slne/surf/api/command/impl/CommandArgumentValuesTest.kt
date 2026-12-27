package dev.slne.surf.api.command.impl

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.builder.RequiredArgumentBuilder
import dev.slne.surf.api.command.CommandArgument
import dev.slne.surf.api.command.argument.greedyString
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.map
import dev.slne.surf.api.command.parse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.assertEquals
import kotlin.test.assertIs

private const val CONCURRENT_RUNS = 200

class CommandArgumentValuesTest {

    @Test
    fun `arguments resolve from left to right, omitted ones with their default`() {
        val lines = ArrayList<String>()
        val command = RunnableCommand(
            command("give") {
                val item = argument("item", word())
                val count = argument("count", word().default("1"))
                val note = argument("note", word().orElse { "${count()} of ${item()}" })

                executes { lines += "${item()}, ${count()}, ${note()}" }
            },
        )

        command.execute("give stone")
        command.execute("give stone 2")
        command.execute("give stone 2 free")

        assertEquals(
            listOf("stone, 1, 1 of stone", "stone, 2, 2 of stone", "stone, 2, free"),
            lines,
        )
    }

    @Test
    fun `the contexts describe the execution and the argument being resolved`() {
        val lines = ArrayList<String>()
        val command = RunnableCommand(
            command("give") {
                val item = argument(
                    "item",
                    word().map { text -> "$name=$argumentInput of '$input' as $text" },
                )

                executes {
                    lines += item()
                    lines += "$input ${hasPermission("give.use")} ${brigadier.input}"
                }
            },
        )
        val source = sourceWith("give.use")

        command.execute("give stone", source)

        assertEquals(
            listOf("item=stone of 'give stone' as stone", "give stone true give stone"),
            lines,
        )
    }

    @Test
    fun `an argument cannot be read before it is resolved`() {
        lateinit var later: CommandArgument<String>
        val command = RunnableCommand(
            command("give") {
                argument("item", word().map { later() })
                later = argument("count", word())

                executes { }
            },
        )
        val source = sourceWith()

        val events = CapturedLog.during { command.execute("give stone 2", source) }

        val thrown = assertIs<IllegalStateException>(events.single().thrown)
        assertEquals("Argument <count> is not resolved yet.", thrown.message)
    }

    @Test
    fun `runs that are in flight at the same time do not mix their values`() {
        val gate = CompletableDeferred<Unit>()
        val values = ConcurrentLinkedQueue<Pair<String, String>>()
        val command = RunnableCommand(
            command("echo") {
                val first = argument("first", word().parse { text -> text.also { gate.await() } })
                val second = argument("second", word().parse { text -> text.also { yield() } })

                executes { values.add(first() to second()) }
            },
        )

        repeat(CONCURRENT_RUNS) { run -> command.execute("echo a$run b$run") }
        gate.complete(Unit)
        command.awaitRuns()

        assertEquals(CONCURRENT_RUNS, values.size)
        assertEquals(List(CONCURRENT_RUNS) { run -> "a$run" to "b$run" }.toSet(), values.toSet())
    }

    @Test
    fun `two targets of one line resolve their argument against their own source`() {
        val targets = listOf(TestSender(), TestSender())
        val values = ConcurrentLinkedQueue<Pair<TestSender, TestSender>>()
        val command = RunnableCommand(
            command("who") {
                val target = argument(
                    "target",
                    greedyString().parse { selector ->
                        yield()
                        check(selector == "@s")
                        (brigadier.source as TestSource).sender
                    },
                )

                executes { values.add(sender to target()) }
            },
        )
        command.dispatcher.register(
            LiteralArgumentBuilder
                .literal<TestSource>("foreach")
                .fork(command.dispatcher.root) { targets.map { sender -> TestSource(sender) } },
        )

        command.execute("foreach who @s")
        command.awaitRuns()

        assertEquals(targets.map { sender -> sender to sender }.toSet(), values.toSet())
        assertEquals(2, values.size)
    }

    @Test
    fun `a redirect before the command does not hide its arguments`() {
        val names = ArrayList<String>()
        val command = RunnableCommand(
            command("warp") {
                argument("name", word()) { name ->
                    executes { names += name() }
                }
            },
        )
        val dispatcher = command.dispatcher
        val warp = dispatcher.root.getChild("warp")
        dispatcher.register(LiteralArgumentBuilder.literal<TestSource>("w").redirect(warp))
        val name = RequiredArgumentBuilder
            .argument<TestSource, String>("name", StringArgumentType.word())
            .redirect(dispatcher.root)
        dispatcher.register(LiteralArgumentBuilder.literal<TestSource>("as").then(name))

        command.execute("w spawn")
        command.execute("as bob warp hub")

        assertEquals(listOf("spawn", "hub"), names)
    }
}
