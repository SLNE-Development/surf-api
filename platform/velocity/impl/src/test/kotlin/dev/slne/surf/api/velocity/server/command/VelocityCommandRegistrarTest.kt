package dev.slne.surf.api.velocity.server.command

import com.velocitypowered.api.event.connection.DisconnectEvent
import com.velocitypowered.api.proxy.Player
import dev.slne.surf.api.command.argument.duration
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.fail
import dev.slne.surf.api.command.suggests
import dev.slne.surf.api.command.suggestsWith
import dev.slne.surf.api.messages.adventure.plain
import dev.slne.surf.api.velocity.command.FORWARD_TO_SERVER
import dev.slne.surf.api.velocity.command.command
import dev.slne.surf.api.velocity.command.playerOrThrow
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.TranslatableComponent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds

class VelocityCommandRegistrarTest {

    private val proxy = CommandManagerHarness()

    @AfterTest
    fun closeProxy() {
        proxy.close()
    }

    @Test
    fun `a command runs under its labels in any case on the executor of its plugin`() {
        val threads = CopyOnWriteArrayList<String>()
        proxy.publish(
            command("Shop", "Market") {
                executes { threads += Thread.currentThread().name }
            },
        )

        assertTrue(proxy.run("shop"))
        assertTrue(proxy.run("MARKET"))

        assertEquals(2, threads.size)
        assertTrue(threads.all { thread -> thread.startsWith(PLUGIN_THREAD) }, "ran on $threads")
    }

    @Test
    fun `the registration names no plugin, so velocity keeps the nodes`() {
        proxy.publish(command("shop") { executes { } })

        val meta = assertNotNull(proxy.commandManager.getCommandMeta("shop"))

        assertNull(meta.plugin)
    }

    @Test
    fun `executesResult forwards the line to the backend server`() {
        proxy.publish(
            command("shop") {
                literal("backend") { executesResult { FORWARD_TO_SERVER } }
                literal("proxy") { executesResult { 1 } }
            },
        )

        assertFalse(proxy.run("shop backend"))
        assertTrue(proxy.run("shop proxy"))
    }

    @Test
    fun `a failure reaches the source with its formatting, also after a suspension`() {
        val message = Component.text("Sold out").decorate(TextDecoration.BOLD)
        proxy.publish(
            command("shop") {
                literal("now") { executesResult { fail(message) } }
                literal("later") {
                    executes {
                        delay(10.milliseconds)
                        fail(message)
                    }
                }
            },
        )

        proxy.run("shop now")
        proxy.run("shop later")

        val shown = message.colorIfAbsent(NamedTextColor.RED)
        assertEquals(shown, proxy.nextMessage())
        assertEquals(shown, proxy.nextMessage())
    }

    @Test
    fun `a command that needs a player tells the console so in english`() {
        proxy.publish(command("shop") { executes { playerOrThrow() } })

        proxy.run("shop")

        val message = assertNotNull(proxy.nextMessage())
        assertEquals("A player is required to run this command here", message.plain())
    }

    @Test
    fun `the console reads a failure of the dsl in english with the typed text`() {
        proxy.publish(
            command("mute") {
                literal("for") {
                    argument("time", duration()) { executes { } }
                }
                literal("check") {
                    argument("time", duration()) { executesResult { 1 } }
                }
            },
        )

        proxy.run("mute for abc")
        proxy.run("mute check abc")

        repeat(2) {
            val text = assertNotNull(proxy.nextMessage()).plain()
            assertContains(text, "Invalid value \"abc\"")
            assertFalse("argument.enum.invalid" in text, text)
        }
    }

    @Test
    fun `a player gets the key and the typed text of a failure of the dsl`() {
        proxy.publish(
            command("mute") {
                argument("time", duration()) { executes { } }
            },
        )

        proxy.run("mute abc", proxy.player)

        val message = assertNotNull(proxy.nextMessage())
        val translation = assertIs<TranslatableComponent>(message.children().last())
        assertEquals("argument.enum.invalid", translation.key())
        assertEquals("abc", translation.arguments().single().asComponent().plain())
        assertNull(translation.fallback())
    }

    @Test
    fun `the console reads a reply with a key of the dsl in english`() {
        val message = Component.translatable("permissions.requires.entity")
        proxy.publish(command("shop") { executes { sendReply(message) } })

        proxy.run("shop")

        val reply = assertNotNull(proxy.nextMessage())
        assertEquals("An entity is required to run this command here", reply.plain())
    }

    @Test
    fun `a tooltip of a suggestion keeps its formatting`() {
        val tooltip = Component.text("The spawn", NamedTextColor.GOLD)
        proxy.publish(
            command("warp") {
                val name = word().suggestsWith { suggest("spawn", tooltip = tooltip) }
                argument("name", name) { executes { } }
            },
        )

        val suggestion = proxy.request("warp ").get(10, TimeUnit.SECONDS).list.single()

        assertEquals(tooltip, assertIs<ComponentLike>(suggestion.tooltip).asComponent())
    }

    @Test
    fun `a source without the permission is offered no protected literal and no argument`() {
        proxy.publish(
            command("home") {
                argument("name", word().suggests { listOf("base") }) { executes { } }
                literal("delete") {
                    permission("home.delete")
                    executes { }
                }
                literal("admin") {
                    permission("home.admin")
                    argument("owner", word().suggests { listOf("notch") }) { executes { } }
                }
            },
        )

        assertEquals(listOf("base"), proxy.suggestions("home "))
        assertEquals(emptyList(), proxy.suggestions("home admin "))
        assertEquals(setOf("name"), proxy.clientNodes("home"))

        proxy.permissions += "home.delete"

        assertEquals(listOf("base", "delete"), proxy.suggestions("home "))
        assertEquals(setOf("name", "delete"), proxy.clientNodes("home"))
    }

    @Test
    fun `a disconnect cancels the suggestion requests of the player`() {
        val started = CompletableFuture<Unit>()
        val cancelled = CompletableFuture<Unit>()
        proxy.publish(
            command("warp") {
                val name = word().suggestsWith {
                    try {
                        started.complete(Unit)
                        awaitCancellation()
                    } finally {
                        cancelled.complete(Unit)
                    }
                }
                argument("name", name) { executes { } }
            },
        )
        val playerUuid = UUID.randomUUID()
        val player = mockk<Player> { every { uniqueId } returns playerUuid }

        val request = proxy.request("warp ", player)
        started.get(10, TimeUnit.SECONDS)
        assertFalse(request.isDone)
        CommandRequestDisconnectListener(proxy.registrar).onDisconnect(
            DisconnectEvent(player, DisconnectEvent.LoginStatus.SUCCESSFUL_LOGIN),
        )

        assertTrue(request.get(10, TimeUnit.SECONDS).isEmpty)
        cancelled.get(10, TimeUnit.SECONDS)
    }
}
