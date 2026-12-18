package dev.slne.surf.api.minestom.server.console

import net.minestom.server.command.CommandManager
import net.minestom.server.command.builder.Command
import kotlin.test.Test
import kotlin.test.assertEquals

class ConsoleFeatureTest {
    private val commandManager = CommandManager()
    private val log = ArrayList<String>()

    private val feature = ConsoleFeature(
        ConsoleFeatureBuilder().apply {
            onInterrupt = { log.add("interrupt") }
        },
    )

    @Test
    fun `stop requests the shutdown while no stop command is registered`() {
        feature.runCommand(commandManager, "stop")

        assertEquals(listOf("interrupt"), log)
    }

    @Test
    fun `stop runs the registered stop command instead of requesting the shutdown`() {
        val stop = Command("stop")
        stop.setDefaultExecutor { _, _ -> log.add("command") }
        commandManager.register(stop)

        feature.runCommand(commandManager, "stop")

        assertEquals(listOf("command"), log)
    }

    @Test
    fun `other lines never request the shutdown`() {
        val say = Command("say")
        say.setDefaultExecutor { _, _ -> log.add("say") }
        commandManager.register(say)

        feature.runCommand(commandManager, "say")
        feature.runCommand(commandManager, "unknown")

        assertEquals(listOf("say"), log)
    }
}
