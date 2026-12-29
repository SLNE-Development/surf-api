package dev.slne.surf.api.velocity.server.command

import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.server.RegisteredServer
import com.velocitypowered.api.proxy.server.ServerInfo
import com.velocitypowered.proxy.util.TranslatableMapper
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.velocity.command.command
import dev.slne.surf.api.velocity.command.player
import dev.slne.surf.api.velocity.command.server
import io.mockk.every
import io.mockk.mockk
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TranslatableComponent
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.net.InetSocketAddress
import java.util.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class VelocityArgumentsTest {

    private val proxy = CommandManagerHarness()
    private val root = AnnotationConfigApplicationContext().apply { refresh() }
    private val notch = mockk<Player> { every { username } returns "Notch" }
    private val notchUuid = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5")
    private val lobby = mockk<RegisteredServer> {
        every { serverInfo } returns ServerInfo(
            "lobby",
            InetSocketAddress.createUnresolved("localhost", 25565),
        )
    }
    private val quoted = mockk<RegisteredServer> {
        every { serverInfo } returns ServerInfo(
            "eu:hub",
            InetSocketAddress.createUnresolved("localhost", 25566),
        )
    }
    private val values = CopyOnWriteArrayList<Any>()

    init {
        every { proxy.server.allPlayers } returns listOf(notch)
        every { proxy.server.getPlayer(any<String>()) } returns Optional.empty()
        every { proxy.server.getPlayer("notch") } returns Optional.of(notch)
        every { proxy.server.getPlayer(any<UUID>()) } returns Optional.empty()
        every { proxy.server.getPlayer(notchUuid) } returns Optional.of(notch)
        every { proxy.server.allServers } returns listOf(lobby, quoted)
        every { proxy.server.getServer(any()) } returns Optional.empty()
        every { proxy.server.getServer("lobby") } returns Optional.of(lobby)
        every { proxy.server.getServer("eu:hub") } returns Optional.of(quoted)
        root.beanFactory.registerSingleton("surfProxyServer", proxy.server)
        SurfContexts.install(root)

        proxy.publish(
            command("msg") {
                val target = argument("target", player())
                executesResult {
                    values += target()
                    1
                }
            },
            command("join") {
                val target = argument("server", server())
                executes { values += target() }
            },
        )
    }

    @AfterTest
    fun close() {
        SurfContexts.uninstall()
        root.close()
        proxy.close()
    }

    @Test
    fun `a player and a server are suggested and read by name`() {
        assertEquals(listOf("Notch"), proxy.suggestions("msg n"))
        assertEquals(listOf("lobby"), proxy.suggestions("join l"))

        proxy.run("msg notch")
        proxy.run("join lobby")

        assertEquals(listOf(notch, lobby), values.toList())
    }

    @Test
    fun `a player is read by uuid in any case`() {
        proxy.run("msg $notchUuid")
        proxy.run("msg ${notchUuid.toString().uppercase()}")

        assertEquals(listOf(notch, notch), values.toList())
    }

    @Test
    fun `a uuid that no online player has fails the command`() {
        proxy.run("msg ${UUID.randomUUID()}", proxy.player)

        assertEquals("argument.player.unknown", translationKey(proxy.nextMessage()))
        assertEquals(emptyList(), values.toList())
    }

    @Test
    fun `a server whose name is no word is suggested and read in quotes`() {
        assertEquals(listOf("\"eu:hub\""), proxy.suggestions("join \""))

        proxy.run("join \"eu:hub\"")

        assertEquals(listOf(quoted), values.toList())
    }

    @Test
    fun `a player who is not online and an unknown server fail the command`() {
        proxy.run("msg jeb_", proxy.player)
        proxy.run("join nowhere", proxy.player)

        assertEquals("argument.player.unknown", translationKey(proxy.nextMessage()))
        assertEquals("argument.enum.invalid", translationKey(proxy.nextMessage()))
        assertEquals(emptyList(), values.toList())
    }

    @Test
    fun `the console of the proxy reads a failure in english`() {
        proxy.run("msg jeb_")
        proxy.run("join nowhere")

        assertContains(consoleText(proxy.nextMessage()), "That player does not exist")
        assertContains(consoleText(proxy.nextMessage()), "Invalid value \"nowhere\"")
    }

    private fun consoleText(message: Component?): String {
        val serializer = PlainTextComponentSerializer.builder()
            .flattener(TranslatableMapper.FLATTENER)
            .build()

        return serializer.serialize(checkNotNull(message))
    }

    private fun translationKey(message: Component?): String? {
        return message?.children()
            ?.filterIsInstance<TranslatableComponent>()
            ?.singleOrNull()
            ?.key()
    }
}
