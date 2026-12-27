package dev.slne.surf.api.paper.server.impl.npc

import dev.slne.surf.api.npc.impl.NpcState
import dev.slne.surf.api.npc.impl.body.NpcBodies
import io.mockk.*
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.key.Key
import org.bukkit.Chunk
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.entity.Entity
import org.bukkit.event.world.EntitiesLoadEvent
import org.bukkit.event.world.EntitiesUnloadEvent
import org.bukkit.event.world.WorldUnloadEvent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.function.Consumer
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PaperNpcPlatformTest {

    private val fake = FakeNpcServer()
    private val platform = fake.platform

    @AfterEach
    fun closeServer() {
        fake.close()
    }

    @Test
    fun `a task runs on the region of its location`() {
        assertTrue(platform.execute(fake.location) {})

        val position = Location(fake.world, 1.5, 64.0, 17.5)
        verify { fake.regionScheduler.execute(fake.plugin, position, any<Runnable>()) }
    }

    @Test
    fun `a task is refused without a world, during a server stop and before surf-api is enabled`() {
        val elsewhere = fake.location.copy(worldKey = Key.key("a", "b"))
        assertFalse(platform.execute(elsewhere) {})

        every { fake.server.isStopping } returns true
        assertFalse(platform.execute(fake.location) {})

        every { fake.server.isStopping } returns false
        every { fake.plugin.isEnabled } returns false
        assertFalse(platform.execute(fake.location) {})

        verify { fake.regionScheduler wasNot Called }
    }

    @Test
    fun `the chunk of a location is loaded in a loaded world only`() {
        assertTrue(platform.isChunkLoaded(fake.location))
        assertFalse(platform.isChunkLoaded(fake.location.copy(x = 20.0)))
        assertFalse(platform.isChunkLoaded(fake.location.copy(worldKey = Key.key("a", "b"))))
    }

    @Test
    fun `the repeating task starts once surf-api is enabled`() = runTest {
        var runs = 0
        val task = slot<Consumer<ScheduledTask>>()
        every {
            fake.globalScheduler.runAtFixedRate(fake.plugin, capture(task), 20, 20)
        } returns mockk()
        every { fake.plugin.isEnabled } returns false

        platform.scheduleRepeating(20) { runs++ }

        verify { fake.globalScheduler wasNot Called }

        every { fake.plugin.isEnabled } returns true
        platform.onEnable()
        task.captured.accept(mockk())

        assertEquals(1, runs)
    }

    @Test
    fun `an unload removes the body entities of the chunk and no other entity`() {
        platform.spawn(fake.npc(), NpcState(fake.location))
        val other = mockk<Entity>(relaxed = true)
        val event = mockk<EntitiesUnloadEvent> {
            every { entities } returns listOf(other, fake.mannequin)
        }

        PaperNpcChunkListener(platform, mockk()).onEntitiesUnload(event)

        verify { fake.mannequin.remove() }
        verify(exactly = 0) { other.remove() }
        assertTrue(platform.bodyEntities.isEmpty())
    }

    @Test
    fun `a world unload removes the body entities of the world and no other entity`() {
        platform.spawn(fake.npc(), NpcState(fake.location))
        val other = mockk<Entity>(relaxed = true)
        every { fake.world.entities } returns listOf(other, fake.mannequin)
        val event = mockk<WorldUnloadEvent> {
            every { world } returns fake.world
        }

        PaperNpcChunkListener(platform, mockk()).onWorldUnload(event)

        verify { fake.mannequin.remove() }
        verify(exactly = 0) { other.remove() }
        assertTrue(platform.bodyEntities.isEmpty())
    }

    @Test
    fun `a load of entities reports its chunk`() {
        val bodies = mockk<NpcBodies>(relaxed = true)
        val chunk = mockk<Chunk> {
            every { x } returns 3
            every { z } returns -4
        }
        val event = mockk<EntitiesLoadEvent> {
            every { world } returns fake.world
            every { this@mockk.chunk } returns chunk
        }

        PaperNpcChunkListener(platform, bodies).onEntitiesLoad(event)

        verify { bodies.chunkLoaded(NamespacedKey.minecraft("overworld"), 3, -4) }
    }
}
