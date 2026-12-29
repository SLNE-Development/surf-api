package dev.slne.surf.api.command.impl

import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.impl.registration.CommandLabels
import kotlin.concurrent.thread
import kotlin.test.*

class CommandRegistryTest {
    private val labels = CommandLabels()
    private val registry = registryOf("Shop", labels)
    private val otherRegistry = registryOf("Jobs", labels)

    @Test
    fun `the registered commands are returned in their order`() {
        registry.register(emptyCommand("warp"))
        registry.register(emptyCommand("home"))

        assertEquals(listOf("warp", "home"), registry.completedNames())
    }

    @Test
    fun `a label that the owner has already fails and names both commands`() {
        registry.register(WarpCommand())

        val failure = assertFailsWith<CommandDefinitionException> {
            registry.register(TeleportCommand())
        }

        assertEquals(
            "Command '/teleport': the label 'warp' of /teleport (TeleportCommand) is already " +
                    "taken by /warp (WarpCommand) of Shop",
            failure.message,
        )
        assertEquals(listOf("warp"), registry.completedNames())
    }

    @Test
    fun `a label of another owner on the same dispatcher is rejected`() {
        registry.register(WarpCommand())

        val failure = assertFailsWith<CommandDefinitionException> {
            otherRegistry.register(TeleportCommand())
        }

        assertContains(assertNotNull(failure.message), "taken by /warp (WarpCommand) of Shop")
        assertEquals(emptyList(), otherRegistry.completedNames())
    }

    @Test
    fun `registries of separate dispatchers can share a label`() {
        val separate = registryOf("Jobs", CommandLabels())

        registry.register(emptyCommand("warp"))
        separate.register(emptyCommand("warp"))

        assertEquals(listOf("warp"), registry.completedNames())
        assertEquals(listOf("warp"), separate.completedNames())
    }

    @Test
    fun `a rejected command leaves its other labels free`() {
        registry.register(emptyCommand("warp"))
        assertFailsWith<CommandDefinitionException> {
            registry.register(emptyCommand("teleport", "warp"))
        }

        otherRegistry.register(emptyCommand("teleport"))

        assertEquals(listOf("teleport"), otherRegistry.completedNames())
    }

    @Test
    fun `a label that no command line can hold is rejected`() {
        for (label in listOf("", "shop list", "shop\tlist")) {
            assertFailsWith<CommandDefinitionException>("'$label'") {
                registry.register(emptyCommand("shop", label))
            }
        }

        registry.register(emptyCommand("shop"))
        assertEquals(listOf("shop"), registry.completedNames())
    }

    @Test
    fun `labels with the same key are one label`() {
        val ignoringCase = CommandLabels { label -> label.lowercase() }
        registryOf("Shop", ignoringCase).register(emptyCommand("Warp"))

        val failure = assertFailsWith<CommandDefinitionException> {
            registryOf("Jobs", ignoringCase).register(emptyCommand("warp"))
        }

        assertContains(assertNotNull(failure.message), "is already taken by /Warp")
    }

    @Test
    fun `a wrong definition is not registered and takes no label`() {
        assertFailsWith<CommandDefinitionException> { registry.register(command("warp") {}) }

        otherRegistry.register(emptyCommand("warp"))

        assertEquals(emptyList(), registry.completedNames())
        assertEquals(listOf("warp"), otherRegistry.completedNames())
    }

    @Test
    fun `a registration after the enable phase names the command and points to a requirement`() {
        registry.complete()

        val failure = assertFailsWith<IllegalStateException> {
            registry.register(emptyCommand("warp"))
        }

        assertEquals(
            "The command /warp cannot be registered after the enable phase of Shop; declare it " +
                    "at startup and switch it with requires { }.",
            failure.message,
        )
        assertEquals(emptyList(), registry.completedNames())
    }

    @Test
    fun `asking whether a label is taken does not wait for a command that is being defined`() {
        var isAnswered = false
        val slow = command<TestSender>("slow") {
            val reader = thread { labels.isTaken("warp") }
            reader.join(5_000)
            isAnswered = !reader.isAlive
            executes { }
        }

        registry.register(slow)

        assertTrue(isAnswered)
        assertTrue(labels.isTaken("slow"))
    }

    @Test
    fun `one of many registrations of a label at the same time succeeds`() {
        val registries = List(32) { index -> registryOf("Plugin$index", labels) }

        val threads = registries.map { candidate ->
            thread {
                try {
                    candidate.register(emptyCommand("warp"))
                } catch (_: CommandDefinitionException) {
                }
            }
        }
        for (thread in threads) {
            thread.join()
        }

        assertEquals(listOf("warp"), registries.flatMap { candidate -> candidate.completedNames() })
    }
}
