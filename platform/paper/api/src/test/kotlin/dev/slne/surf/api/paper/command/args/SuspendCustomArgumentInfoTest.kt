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
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * Guards the meaning of CommandAPI's `CustomArgumentInfo` that [SuspendCustomArgument] hands to its
 * parser, and that Minestom and Velocity follow: `input` is the raw text and `currentInput` is the
 * parsed base value.
 */
class SuspendCustomArgumentInfoTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val commandSender = mockk<CommandSender>()
    private val source = Any()

    @BeforeEach
    fun installPlatform() {
        val bukkitSender = mockk<BukkitCommandSender<CommandSender>>()
        val platform = mockk<CommandAPIBukkit<Any>>()
        every { bukkitSender.source } returns commandSender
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
    fun `the info carries the sender, the raw input and the parsed base value`() {
        val argument = RecordingArgument(scope)
        val context = contextOf("t 007")
        val previousArgs = CommandArguments(arrayOf(), emptyMap(), arrayOf(), emptyMap(), "/t")

        runBlocking { argument.parseArgument(context, "amount", previousArgs).await() }

        val info = argument.info ?: error("The parser was not called")
        assertSame(commandSender, info.sender)
        assertEquals("007", info.input)
        assertEquals(7, info.currentInput)
    }

    private fun contextOf(input: String): CommandContext<Any> {
        val dispatcher = CommandDispatcher<Any>()
        dispatcher.register(
            literal<Any>("t").then(
                argument<Any, Int>("amount", IntegerArgumentType.integer()),
            ),
        )

        return dispatcher.parse(input, source).context.build(input)
    }

    private class RecordingArgument(scope: CoroutineScope) :
        SuspendCustomArgument<Int, Int>(IntegerArgument("amount"), scope) {

        @Volatile
        var info: CustomArgumentInfo<Int>? = null
            private set

        override suspend fun CoroutineScope.parse(info: CustomArgumentInfo<Int>): Int {
            this@RecordingArgument.info = info

            return info.currentInput
        }
    }
}
