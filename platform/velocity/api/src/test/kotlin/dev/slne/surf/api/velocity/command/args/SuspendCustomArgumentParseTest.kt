package dev.slne.surf.api.velocity.command.args

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder.literal
import com.mojang.brigadier.builder.RequiredArgumentBuilder.argument
import com.mojang.brigadier.context.CommandContext
import com.velocitypowered.api.command.CommandSource
import dev.jorel.commandapi.arguments.IntegerArgument
import dev.jorel.commandapi.executors.CommandArguments
import io.mockk.mockk
import kotlinx.coroutines.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * Guards the meaning of [SuspendCustomArgument.CustomArgumentInfo.input] and
 * [SuspendCustomArgument.CustomArgumentInfo.currentInput]: the raw text and the parsed base value.
 */
class SuspendCustomArgumentParseTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val source = mockk<CommandSource>()

    @AfterEach
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun `the info carries the sender, the raw input and the parsed base value`() {
        val argument = RecordingArgument(scope)
        val context = contextOf("t 007")

        runBlocking { argument.parseArgument(context, "amount", noPreviousArgs()).await() }

        val info = argument.info ?: error("The parser was not called")
        assertSame(source, info.sender)
        assertEquals("007", info.input)
        assertEquals(7, info.currentInput)
    }

    private fun contextOf(input: String): CommandContext<CommandSource> {
        val dispatcher = CommandDispatcher<CommandSource>()
        dispatcher.register(
            literal<CommandSource>("t").then(
                argument<CommandSource, Int>("amount", IntegerArgumentType.integer()),
            ),
        )

        return dispatcher.parse(input, source).context.build(input)
    }

    private fun noPreviousArgs(): CommandArguments {
        return CommandArguments(arrayOf(), emptyMap(), arrayOf(), emptyMap(), "/t")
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
