package dev.slne.surf.api.paper.server.impl.npc

import com.destroystokyo.paper.SkinParts
import dev.slne.surf.api.npc.NpcPose
import dev.slne.surf.api.npc.NpcSkinPart
import dev.slne.surf.api.npc.impl.*
import io.mockk.*
import io.papermc.paper.threadedregions.scheduler.EntityScheduler
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.entity.Pose
import org.bukkit.entity.TextDisplay
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.*
import kotlin.test.*

class PaperNpcBodyTest {

    private val fake = FakeNpcServer()
    private val npc = fake.npc()
    private val tagged = NpcState(fake.location, nameTag = Component.text("Guide"))
    private val untagged = NpcState(fake.location)

    @AfterEach
    fun closeServer() {
        unmockkStatic(BODY_FILE)
        unmockkStatic(SkinParts::class)
        fake.close()
    }

    @Test
    fun `the name tag rides the mannequin before both enter the world in one call`() {
        fake.platform.spawn(npc, tagged)

        verifyOrder {
            fake.mannequin.addPassenger(fake.nameTag)
            fake.world.addEntity(fake.mannequin)
        }
        verify(exactly = 1) { fake.world.addEntity(any<Entity>()) }
    }

    @Test
    fun `both entities are mapped to the npc before they enter the world`() {
        var mapped = emptyMap<UUID, ManagedNpc>()
        fake.duringAdd = { mapped = HashMap(fake.platform.bodyEntities) }

        fake.platform.spawn(npc, tagged)

        assertEquals(mapOf(fake.mannequin.uniqueId to npc, fake.nameTag.uniqueId to npc), mapped)
    }

    @Test
    fun `neither entity is saved, heard or hurt, and the mannequin stays where it is`() {
        fake.platform.spawn(npc, tagged)

        for (entity in listOf(fake.mannequin, fake.nameTag)) {
            verify {
                entity.isPersistent = false
                entity.isSilent = true
                entity.isInvulnerable = true
            }
        }
        verify {
            fake.mannequin.isImmovable = true
            fake.mannequin.setGravity(false)
            fake.mannequin.isCollidable = false
            fake.mannequin.description = null
        }
    }

    @Test
    fun `the mannequin has no physics, so a size change does not move it`() {
        fake.platform.spawn(npc, untagged)

        verifyOrder {
            fake.mannequin.setNoPhysics(true)
            fake.world.addEntity(fake.mannequin)
        }
    }

    @Test
    fun `an npc without a name tag has no text display`() {
        fake.platform.spawn(npc, untagged)

        verify(exactly = 0) { fake.world.createEntity(any(), TextDisplay::class.java) }
    }

    @Test
    fun `a refused spawn of one entity removes both and their entries`() {
        for (refused in listOf(fake.mannequin, fake.nameTag)) {
            fake.isRefused = { it === refused }

            assertNull(fake.platform.spawn(npc, tagged))

            assertFalse(fake.mannequin.isValid)
            assertFalse(fake.nameTag.isValid)
            assertTrue(fake.platform.bodyEntities.isEmpty())
        }
    }

    @Test
    fun `an unloaded world refuses the spawn`() {
        val elsewhere = NpcState(fake.location.copy(worldKey = Key.key("a", "b")))

        assertNull(fake.platform.spawn(npc, elsewhere))
    }

    @Test
    fun `a body is intact while both entities are valid and at the spawn position`() {
        val body = spawn(tagged)

        assertTrue(body.isIntact)

        every { fake.mannequin.location } returns Location(fake.world, 1.5, 65.0, 17.5)
        assertFalse(body.isIntact)

        every { fake.mannequin.location } returns Location(fake.world, 1.5, 64.0, 17.5, 90f, 0f)
        assertTrue(body.isIntact)

        fake.invalidate(fake.nameTag)
        assertFalse(body.isIntact)
    }

    @Test
    fun `a change writes only what differs`() {
        val helmet = mockk<ItemStack>()
        val worn = mockk<ItemStack>()
        mockkStatic(BODY_FILE)
        every { helmet.withoutModifiersAndEnchantments() } returns worn
        val body = spawn(untagged)
        clearMocks(fake.mannequin, answers = false)

        val changed = untagged.copy(
            pose = NpcPose.SNEAKING,
            equipment = mapOf(NpcEquipmentSlot.HELMET to helmet),
        )
        body.apply(NpcStateChange(previous = untagged, state = changed))

        verify {
            fake.mannequin.setPose(Pose.SNEAKING, true)
            fake.mannequin.equipment.setItem(EquipmentSlot.HEAD, worn, true)
        }
        verify(exactly = 0) {
            fake.mannequin.setRotation(any<Float>(), any<Float>())
            fake.mannequin.profile = any()
            fake.mannequin.getAttribute(any())
            fake.mannequin.setSkinParts(any())
        }
    }

    /**
     * A spawn leaves out a value equal to the default of the entity, which is `0` for the skin
     * layers, and a client then shows all of them.
     */
    @Test
    fun `hiding every skin layer writes a value that a spawn carries`() {
        mockkStatic(SkinParts::class)
        every { SkinParts.allParts() } returns mockk(relaxed = true) { every { raw } returns 0 }
        val written = slot<SkinParts>()

        fake.platform.spawn(npc, untagged.copy(hiddenSkinParts = NpcSkinPart.entries.toSet()))

        verify { fake.mannequin.setSkinParts(capture(written)) }
        assertEquals(0x80, written.captured.raw)
    }

    @Test
    fun `a new yaw and pitch turn the mannequin`() {
        val body = spawn(untagged)
        val turned = untagged.copy(location = fake.location.copy(yaw = 90f, pitch = 20f))

        body.apply(NpcStateChange(previous = untagged, state = turned))

        verify { fake.mannequin.setRotation(90f, 20f) }
    }

    @Test
    fun `a name tag is added and removed without a new mannequin`() {
        val body = spawn(untagged)

        body.apply(NpcStateChange(previous = untagged, state = tagged))

        assertTrue(fake.nameTag.isValid)
        assertEquals(npc, fake.platform.bodyEntities[fake.nameTag.uniqueId])
        verify { fake.mannequin.addPassenger(fake.nameTag) }

        body.apply(NpcStateChange(previous = tagged, state = untagged))

        assertFalse(fake.nameTag.isValid)
        assertNull(fake.platform.bodyEntities[fake.nameTag.uniqueId])
        assertTrue(body.isIntact)
        verify(exactly = 0) { fake.mannequin.remove() }
    }

    @Test
    fun `a new text and background change the existing name tag`() {
        val body = spawn(tagged)
        val renamed = tagged.copy(nameTag = Component.text("Shop"), hasNameTagBackground = true)

        body.apply(NpcStateChange(previous = tagged, state = renamed))

        verify {
            fake.nameTag.text(Component.text("Shop"))
            fake.nameTag.isDefaultBackground = true
        }
        verify(exactly = 1) { fake.world.createEntity(any(), TextDisplay::class.java) }
    }

    @Test
    fun `a refused name tag that is added later takes the mannequin with it`() {
        val body = spawn(untagged)
        fake.isRefused = { it === fake.nameTag }

        body.apply(NpcStateChange(previous = untagged, state = tagged))

        assertFalse(fake.mannequin.isValid)
        assertFalse(body.isIntact)
        assertTrue(fake.platform.bodyEntities.isEmpty())
    }

    @Test
    fun `a flush removes a body whose name tag was dismounted`() {
        val body = spawn(tagged)
        fake.dismountNameTag()

        body.apply(NpcStateChange(previous = tagged, state = tagged))

        assertFalse(fake.mannequin.isValid)
        assertFalse(fake.nameTag.isValid)
    }

    @Test
    fun `an entity of another region is removed on its own thread`() {
        val body = spawn(tagged)
        val scheduler = mockk<EntityScheduler>(relaxed = true)
        every { fake.nameTag.scheduler } returns scheduler
        every { fake.server.isOwnedByCurrentRegion(fake.nameTag) } returns false

        body.remove()

        verify { scheduler.run(fake.plugin, any(), any()) }
        verify(exactly = 0) { fake.nameTag.remove() }
        verify { fake.mannequin.remove() }
        assertTrue(fake.platform.bodyEntities.isEmpty())
    }

    @Test
    fun `a body that was removed before is not removed again`() {
        val body = spawn(tagged)
        body.remove()

        body.remove()

        verify(exactly = 1) {
            fake.mannequin.remove()
            fake.nameTag.remove()
        }
    }

    @Test
    fun `while the server stops a body neither runs tasks nor schedules removals`() {
        val body = spawn(tagged)
        val scheduler = mockk<EntityScheduler>(relaxed = true)
        every { fake.nameTag.scheduler } returns scheduler
        every { fake.mannequin.scheduler } returns scheduler
        every { fake.server.isOwnedByCurrentRegion(fake.nameTag) } returns false
        every { fake.server.isStopping } returns true

        assertFalse(body.execute(task = {}, retired = {}))
        body.remove()

        verify { scheduler wasNot Called }
    }

    private fun spawn(state: NpcState): NpcBody {
        return assertNotNull(fake.platform.spawn(npc, state))
    }

    private companion object {
        const val BODY_FILE = "dev.slne.surf.api.paper.server.impl.npc.PaperNpcBodyKt"
    }
}
