package dev.slne.surf.api.paper.server.command

import com.mojang.brigadier.LiteralMessage
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.coroutine.PaperDispatchersElement
import io.mockk.*
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.MessageComponentSerializer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import net.kyori.adventure.identity.Identity
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Location
import org.bukkit.Server
import org.bukkit.World
import org.bukkit.command.BlockCommandSender
import org.bukkit.command.CommandSender
import org.bukkit.command.ConsoleCommandSender
import org.bukkit.command.RemoteConsoleCommandSender
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import java.util.*
import kotlin.test.*

class PaperCommandPlatformTest {

    private val overworld = worldWithSpawnAt(x = 8.0)
    private val spawnDimension = worldWithSpawnAt(x = 100.0)
    private val server = mockk<Server> {
        every { worlds } returns listOf(overworld, spawnDimension)
        every { respawnWorld } returns spawnDimension
    }
    private val mainThread = mockk<CoroutineDispatcher>()
    private val entityThread = mockk<CoroutineDispatcher>()
    private val regionThread = mockk<CoroutineDispatcher>()
    private val dispatchers = mockk<PaperDispatchers> {
        every { main } returns mainThread
        every { entity(any()) } returns entityThread
        every { region(any<Location>()) } returns regionThread
    }
    private val scope = CoroutineScope(Job() + PaperDispatchersElement(dispatchers))
    private val platform = PaperCommandPlatform(server)

    @AfterTest
    fun restore() {
        unmockkAll()
    }

    @Test
    fun `a source with an executor belongs to the thread of that entity`() {
        val executor = mockk<Entity>()
        val source = sourceOf(mockk<ConsoleCommandSender>(), executor = executor)
        every { server.isOwnedByCurrentRegion(executor) } returns false

        assertFalse(platform.isOwned(source))
        assertSame(entityThread, platform.dispatcherOf(source, scope))
    }

    @Test
    fun `an unmoved console belongs to the global region`() {
        val source = sourceOf(mockk<ConsoleCommandSender>(), spawnDimension.spawnOfSource())
        every { server.isGlobalTickThread } returns true

        assertTrue(platform.isOwned(source))
        assertSame(mainThread, platform.dispatcherOf(source, scope))
    }

    @Test
    fun `an unmoved remote console is in the overworld at the respawn point of the server`() {
        val location = spawnDimension.spawnOfSource().apply { world = overworld }
        val source = sourceOf(mockk<RemoteConsoleCommandSender>(), location)

        assertSame(mainThread, platform.dispatcherOf(source, scope))
    }

    @Test
    fun `a console that execute moved belongs to the region at its location`() {
        val console = mockk<ConsoleCommandSender>()
        val moved = listOf(
            spawnDimension.spawnOfSource().add(1.0, 0.0, 0.0),
            spawnDimension.spawnOfSource().apply { yaw = 90f },
            spawnDimension.spawnOfSource().apply { world = overworld },
        )

        for (location in moved) {
            val source = sourceOf(console, location)
            every { server.isOwnedByCurrentRegion(location) } returns true

            assertTrue(platform.isOwned(source), "$location")
            assertSame(regionThread, platform.dispatcherOf(source, scope), "$location")
        }
    }

    @Test
    fun `a command block belongs to the region of its location`() {
        val source = sourceOf(mockk<BlockCommandSender>(), spawnDimension.spawnOfSource())

        assertSame(regionThread, platform.dispatcherOf(source, scope))
    }

    @Test
    fun `a player is the same requester for every source and another sender is itself`() {
        val playerUuid = UUID.randomUUID()
        val player = mockk<Player> { every { uniqueId } returns playerUuid }
        val console = mockk<ConsoleCommandSender> {
            every { get(Identity.UUID) } returns Optional.empty()
        }

        assertEquals(playerUuid, platform.requestKey(sourceOf(player)))
        assertSame(console, platform.requestKey(sourceOf(console)))
    }

    @Test
    fun `a sender that is no player but has a uuid is the requester with that uuid`() {
        val senderUuid = UUID.randomUUID()
        val sender = mockk<CommandSender> {
            every { get(Identity.UUID) } returns Optional.of(senderUuid)
        }

        assertEquals(senderUuid, platform.requestKey(sourceOf(sender)))
    }

    @Test
    fun `a failure reaches the sender in red`() {
        val failure = SimpleCommandExceptionType(LiteralMessage("No shop.")).create()
        val serializer = mockk<MessageComponentSerializer> {
            every { deserialize(failure.rawMessage) } returns Component.text("No shop.")
        }
        mockkStatic(MessageComponentSerializer::class)
        every { MessageComponentSerializer.message() } returns serializer
        val sender = mockk<CommandSender>(relaxed = true)

        platform.report(sourceOf(sender), failure)

        verify { sender.sendMessage(Component.text("No shop.", NamedTextColor.RED)) }
    }

    private fun worldWithSpawnAt(x: Double): World {
        val world = mockk<World>()
        every { world.spawnLocation } answers { Location(world, x, 64.0, 0.0, 45f, 0f) }

        return world
    }

    private fun World.spawnOfSource(): Location {
        return spawnLocation.apply { yaw = 0f }
    }

    private fun sourceOf(
        sender: CommandSender,
        location: Location = overworld.spawnLocation,
        executor: Entity? = null,
    ): CommandSourceStack {
        return mockk {
            every { this@mockk.sender } returns sender
            every { this@mockk.location } returns location
            every { this@mockk.executor } returns executor
        }
    }
}
