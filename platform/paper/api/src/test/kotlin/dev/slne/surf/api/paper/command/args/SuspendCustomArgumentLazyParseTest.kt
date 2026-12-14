package dev.slne.surf.api.paper.command.args

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder.literal
import com.mojang.brigadier.builder.RequiredArgumentBuilder.argument
import com.mojang.brigadier.context.CommandContext
import dev.jorel.commandapi.CommandAPIBukkit
import dev.jorel.commandapi.arguments.IntegerArgument
import dev.jorel.commandapi.commandsenders.BukkitCommandSender
import dev.jorel.commandapi.executors.CommandArguments
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.*
import org.bukkit.command.CommandSender
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals

/**
 * Guards that [SuspendCustomArgument] parses only when a suspending executor awaits the value.
 *
 * CommandAPI parses the earlier arguments of every tab-completion request too, and nothing awaits
 * those values. The scope runs on [Dispatchers.Unconfined], so a parse that starts eagerly runs
 * before `parseArgument` returns.
 */
class SuspendCustomArgumentLazyParseTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val source = Any()
    private val runs = AtomicInteger()
    private val argument = CountingArgument(scope, runs)

    @BeforeEach
    fun installPlatform() {
        val bukkitSender = mockk<BukkitCommandSender<CommandSender>>()
        val platform = mockk<CommandAPIBukkit<Any>>()
        every { bukkitSender.source } returns mockk()
        every { platform.getCommandSenderFromCommandSource(source) } returns bukkitSender
        mockkStatic(CommandAPIBukkit::class)
        every { CommandAPIBukkit.get<Any>() } returns platform
    }

    @AfterEach
    fun uninstallPlatform() {
        unmockkStatic(CommandAPIBukkit::class)
        scope.cancel()
    }

    @Test
    fun `parsing the command line for a suggestion starts no parse`() {
        repeat(100) { argument.parseArgument(contextOf("t 7"), "amount", noPreviousArgs()) }

        assertEquals(0, runs.get())
    }

    @Test
    fun `awaiting the value starts the parse once`() {
        val parsed = argument.parseArgument(contextOf("t 7"), "amount", noPreviousArgs())

        assertEquals(14, runBlocking { parsed.await() })
        assertEquals(14, runBlocking { parsed.await() })
        assertEquals(1, runs.get())
    }

    @Test
    fun `parsing without an await leaves nothing registered in the scope`() {
        repeat(100) { argument.parseArgument(contextOf("t 7"), "amount", noPreviousArgs()) }

        assertEquals(0, scope.coroutineContext.job.children.count())
    }

    @Test
    fun `cancelling the scope does not cancel a parse`() {
        val parsed = argument.parseArgument(contextOf("t 7"), "amount", noPreviousArgs())

        scope.cancel()

        assertEquals(14, runBlocking { parsed.await() })
    }

    private fun contextOf(input: String): CommandContext<Any> {
        val dispatcher = CommandDispatcher<Any>()
        dispatcher.register(
            literal<Any>("t").then(
                argument("amount", IntegerArgumentType.integer()),
            ),
        )

        return dispatcher.parse(input, source).context.build(input)
    }

    private fun noPreviousArgs(): CommandArguments {
        return CommandArguments(arrayOf(), emptyMap(), arrayOf(), emptyMap(), "/t")
    }

    private class CountingArgument(scope: CoroutineScope, private val runs: AtomicInteger) :
        SuspendCustomArgument<Int, Int>(IntegerArgument("amount"), scope) {

        override suspend fun CoroutineScope.parse(info: CustomArgumentInfo<Int>): Int {
            runs.incrementAndGet()
            delay(1)

            return info.currentInput * 2
        }
    }
}
