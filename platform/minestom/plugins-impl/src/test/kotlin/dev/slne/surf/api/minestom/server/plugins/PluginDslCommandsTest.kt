package dev.slne.surf.api.minestom.server.plugins

import dev.slne.minestom.fixtures.dsl.DslPlugin
import dev.slne.minestom.fixtures.failingdsl.FailingDslPlugin
import dev.slne.surf.api.minestom.plugin.PluginMeta
import dev.slne.surf.api.minestom.server.impl.command.surf.MinestomCommandRegistrar
import dev.slne.surf.api.minestom.server.plugins.impl.PluginCandidate
import dev.slne.surf.api.minestom.server.plugins.impl.PluginManagerImpl
import dev.slne.surf.api.minestom.server.surfMinestomServer
import dev.slne.surf.api.spring.SurfContexts
import net.kyori.adventure.text.TranslatableComponent
import net.minestom.server.command.builder.CommandResult
import net.minestom.server.coordinate.Pos
import net.minestom.server.network.packet.server.play.SystemChatPacket
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.getBean
import org.springframework.context.ConfigurableApplicationContext
import java.nio.file.Path

@EnvTest
class PluginDslCommandsTest {

    @Test
    fun `the command beans of a plugin run once its enable succeeded`(
        @TempDir directory: Path,
        env: Env,
    ) {
        withManager(directory, DslPlugin::class.java) { manager ->
            val commands = env.process().command()
            val console = commands.consoleSender
            val runsBefore = DslPlugin.runs.get()

            assertFalse(commands.execute(console, DslPlugin.COMMAND).type.isSuccess())

            assertEquals(emptyMap<String, String>(), manager.enable())

            assertTrue(commands.execute(console, DslPlugin.COMMAND).type.isSuccess())
            assertEquals(runsBefore + 1, DslPlugin.runs.get())
        }
    }

    @Test
    fun `the commands of a plugin that failed to enable fail with a message`(
        @TempDir directory: Path,
        env: Env,
    ) {
        withManager(directory, FailingDslPlugin::class.java) { manager ->
            assertEquals(setOf("fixture"), manager.enable().keys)
            val connection = env.createConnection()
            val player = connection.connect(env.createFlatInstance(), Pos.ZERO)
            val messages = connection.trackIncoming(SystemChatPacket::class.java)

            val result = env.process().command().execute(player, FailingDslPlugin.COMMAND)

            assertFalse(result.type.isSuccess())
            assertEquals(0, FailingDslPlugin.runs.get())
            val report = messages.collect().single().message()
            assertTrue(
                report.children().any { part ->
                    part is TranslatableComponent && part.key() == "command.unknown.command"
                },
                "$report",
            )
        }
    }

    private fun CommandResult.Type.isSuccess(): Boolean = this == CommandResult.Type.SUCCESS

    private fun withManager(directory: Path, main: Class<*>, block: (PluginManagerImpl) -> Unit) {
        val server = surfMinestomServer {}

        try {
            val root = SurfContexts.root as ConfigurableApplicationContext
            val manager = PluginManagerImpl(
                directory,
                server.eventNode,
                javaClass.classLoader,
                root,
                root.getBean<MinestomCommandRegistrar>(),
            )

            try {
                val meta = PluginMeta("fixture", main.name)
                val failures = manager.load(listOf(PluginCandidate(meta, jar = null)))
                assertEquals(emptyMap<String, String>(), failures)
                block(manager)
            } finally {
                manager.disableAll()
            }
        } finally {
            server.shutdown()
        }
    }
}
