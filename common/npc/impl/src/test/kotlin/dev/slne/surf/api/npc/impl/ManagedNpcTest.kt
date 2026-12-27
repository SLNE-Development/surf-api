package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.*
import dev.slne.surf.api.npc.impl.body.NpcBodies
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import java.util.*
import kotlin.concurrent.thread
import kotlin.test.*

class ManagedNpcTest {

    private val npcs = OwnedNpcs(owner = "shop", bodies = NpcBodies(FakeNpcPlatform()))
    private val npc = npcs.globalNpc(name = "keeper", location = SPAWN)

    @Test
    fun `a new npc has the documented defaults`() {
        assertEquals("keeper", npc.name)
        assertEquals(SPAWN, npc.location)
        assertNull(npc.nameTag)
        assertFalse(npc.hasNameTagBackground)
        assertNull(npc.skin)
        assertTrue(npc.hiddenSkinParts.isEmpty())
        assertEquals(NpcPose.STANDING, npc.pose)
        assertEquals(1.0, npc.scale)
        assertEquals(NpcRotationType.FIXED, npc.rotationType)
        assertTrue(npc.isVisible)
        assertTrue(npc.properties.isEmpty())
        assertNull(npc.platformEquipment.mainHand)
        assertFalse(npc.isDeleted)
    }

    @Test
    fun `every setting can be written and read`() {
        val skin = NpcSkin(value = "night")
        val elsewhere = SPAWN.copy(x = 8.5, yaw = 90f)

        npc.nameTag = Component.text("Shop")
        npc.hasNameTagBackground = true
        npc.skin = skin
        npc.hiddenSkinParts = setOf(NpcSkinPart.CAPE)
        npc.pose = NpcPose.SNEAKING
        npc.scale = 2.0
        npc.rotationType = NpcRotationType.PER_PLAYER
        npc.isVisible = false
        npc[SHOP_ID] = "main"
        npc.teleport(elsewhere)

        assertEquals(Component.text("Shop"), npc.nameTag)
        assertTrue(npc.hasNameTagBackground)
        assertEquals(skin, npc.skin)
        assertEquals(setOf(NpcSkinPart.CAPE), npc.hiddenSkinParts)
        assertEquals(NpcPose.SNEAKING, npc.pose)
        assertEquals(2.0, npc.scale)
        assertEquals(NpcRotationType.PER_PLAYER, npc.rotationType)
        assertFalse(npc.isVisible)
        assertEquals("main", npc[SHOP_ID])
        assertEquals(mapOf<NpcPropertyKey<*>, Any>(SHOP_ID to "main"), npc.properties)
        assertEquals(elsewhere, npc.location)
    }

    @Test
    fun `stored skin parts do not change with the set of the caller`() {
        val hiddenSkinParts = HashSet(setOf(NpcSkinPart.CAPE, NpcSkinPart.HAT))
        npc.hiddenSkinParts = hiddenSkinParts

        hiddenSkinParts.clear()

        assertEquals(setOf(NpcSkinPart.CAPE, NpcSkinPart.HAT), npc.hiddenSkinParts)
    }

    @Test
    fun `the skin and the hidden skin parts are independent settings`() {
        npc.hiddenSkinParts = setOf(NpcSkinPart.CAPE)
        assertNull(npc.skin)

        npc.update {
            skin = NpcSkin(value = "night")
            onAnotherThread { npc.hiddenSkinParts = setOf(NpcSkinPart.HAT) }
        }

        assertEquals(NpcSkin(value = "night"), npc.skin)
        assertEquals(setOf(NpcSkinPart.HAT), npc.hiddenSkinParts)
    }

    @Test
    fun `changes of different settings made while a block runs both survive`() {
        npc.update {
            scale = 2.0
            platformEquipment.helmet = FakeItem("cap")
            this[SHOP_ID] = "main"

            onAnotherThread {
                npc.pose = NpcPose.SLEEPING
                npc.platformEquipment.boots = FakeItem("boot")
                npc[STOCK] = 3
            }
        }

        assertEquals(2.0, npc.scale)
        assertEquals(NpcPose.SLEEPING, npc.pose)
        assertEquals(FakeItem("cap"), npc.platformEquipment.helmet)
        assertEquals(FakeItem("boot"), npc.platformEquipment.boots)
        assertEquals("main", npc[SHOP_ID])
        assertEquals(3, npc[STOCK])
    }

    @Test
    fun `the block that merges last wins for the same setting`() {
        npc.update {
            scale = 2.0
            onAnotherThread { npc.scale = 3.0 }
        }

        assertEquals(2.0, npc.scale)
    }

    @Test
    fun `no write of many threads is lost`() {
        val viewerNpc = npcs.viewerNpc(name = "guide", location = SPAWN)
        val playerUuids = List(8) { List(200) { UUID.randomUUID() } }

        val writers = playerUuids.mapIndexed { index, ofThread ->
            thread {
                val stock = npcPropertyKey<Int>(Key.key("shop", "stock_$index"))

                for ((count, playerUuid) in ofThread.withIndex()) {
                    viewerNpc.addViewer(playerUuid)
                    viewerNpc.update { this[stock] = count }
                }
            }
        }

        for (writer in writers) {
            writer.join()
        }

        assertEquals(playerUuids.flatten().toSet(), viewerNpc.viewers)
        assertEquals(List(8) { 199 }, viewerNpc.properties.values.toList())
    }

    @Test
    fun `a block that throws changes nothing`() {
        assertFailsWith<IllegalStateException> {
            npc.update {
                scale = 2.0
                platformEquipment.mainHand = FakeItem("emerald")
                this[SHOP_ID] = "main"
                error("boom")
            }
        }

        assertEquals(1.0, npc.scale)
        assertNull(npc.platformEquipment.mainHand)
        assertNull(npc[SHOP_ID])
    }

    @Test
    fun `a read in a block sees the changes of the block on top of the state at its start`() {
        npc.update {
            scale = 2.0
            scale *= 2
            platformEquipment.mainHand = FakeItem("emerald")
            this[SHOP_ID] = "main"
            onAnotherThread { npc.pose = NpcPose.SLEEPING }

            assertEquals(4.0, scale)
            assertEquals(FakeItem("emerald"), platformEquipment.mainHand)
            assertEquals("main", this[SHOP_ID])
            assertEquals(NpcPose.STANDING, pose)
            assertEquals(1.0, npc.scale)
        }

        assertEquals(4.0, npc.scale)
    }

    @Test
    fun `null empties one equipment slot only`() {
        npc.update {
            platformEquipment.mainHand = FakeItem("emerald")
            platformEquipment.offHand = FakeItem("shield")
            platformEquipment.helmet = FakeItem("cap")
            platformEquipment.chestplate = FakeItem("vest")
            platformEquipment.leggings = FakeItem("trousers")
            platformEquipment.boots = FakeItem("boot")
        }

        npc.platformEquipment.leggings = null

        assertEquals(FakeItem("emerald"), npc.platformEquipment.mainHand)
        assertEquals(FakeItem("shield"), npc.platformEquipment.offHand)
        assertEquals(FakeItem("cap"), npc.platformEquipment.helmet)
        assertEquals(FakeItem("vest"), npc.platformEquipment.chestplate)
        assertNull(npc.platformEquipment.leggings)
        assertEquals(FakeItem("boot"), npc.platformEquipment.boots)
    }

    @Test
    fun `a stored item does not change with the item of the caller`() {
        val item = FakeItem("emerald")
        npc.platformEquipment.mainHand = item

        item.type = "dirt"
        (npc.platformEquipment.mainHand as FakeItem).type = "stone"

        assertEquals(FakeItem("emerald"), npc.platformEquipment.mainHand)
    }

    @Test
    fun `a property key with another type throws`() {
        npc[SHOP_ID] = "main"
        val numberKey = npcPropertyKey<Int>(SHOP_ID.key)

        val failure = assertFailsWith<IllegalArgumentException> { npc[numberKey] }

        assertContains(assertNotNull(failure.message), "shop:id")
    }

    @Test
    fun `null removes a property`() {
        npc[SHOP_ID] = "main"
        npc[SHOP_ID] = null

        assertNull(npc[SHOP_ID])
        assertTrue(npc.properties.isEmpty())
    }

    @Test
    fun `a snapshot of the properties does not change afterwards`() {
        npc[SHOP_ID] = "main"
        val snapshot = npc.properties

        npc[STOCK] = 3

        assertEquals(setOf(SHOP_ID), snapshot.keys)
    }

    @Test
    fun `an invalid scale throws and changes nothing`() {
        for (scale in listOf(0.0, 0.06, 16.5, Double.NaN)) {
            assertFailsWith<IllegalArgumentException> { npc.scale = scale }
        }

        assertFailsWith<IllegalArgumentException> {
            npc.update {
                pose = NpcPose.SLEEPING
                scale = 17.0
            }
        }

        assertEquals(1.0, npc.scale)
        assertEquals(NpcPose.STANDING, npc.pose)
    }

    @Test
    fun `both ends of the scale range are valid`() {
        npc.scale = 0.0625
        assertEquals(0.0625, npc.scale)

        npc.scale = 16.0
        assertEquals(16.0, npc.scale)
    }

    @Test
    fun `a draft of a block takes no changes after its block`() {
        lateinit var draft: NpcSettings
        npc.update { draft = this }

        assertFailsWith<IllegalStateException> { draft.scale = 2.0 }
        assertEquals(1.0, npc.scale)
    }

    @Test
    fun `changes after delete do nothing and reads keep the last state`() {
        val viewerUuid = UUID.randomUUID()
        val guide = npcs.viewerNpc(name = "guide", location = SPAWN, viewers = setOf(viewerUuid)) {
            scale = 2.0
            platformEquipment.mainHand = FakeItem("emerald")
        }

        assertTrue(guide.delete())
        assertFalse(guide.delete())

        guide.scale = 3.0
        guide.platformEquipment.mainHand = null
        guide[SHOP_ID] = "main"
        guide.teleport(SPAWN.copy(x = 8.5))
        guide.update { pose = NpcPose.SLEEPING }
        guide.playAnimation(NpcAnimation.HURT)

        assertTrue(guide.isDeleted)
        assertEquals(2.0, guide.scale)
        assertEquals(FakeItem("emerald"), guide.platformEquipment.mainHand)
        assertNull(guide[SHOP_ID])
        assertEquals(SPAWN, guide.location)
        assertEquals(NpcPose.STANDING, guide.pose)
        assertFalse(guide.addViewer(UUID.randomUUID()))
        assertFalse(guide.removeViewer(viewerUuid))
        assertEquals(setOf(viewerUuid), guide.viewers)
    }

    @Test
    fun `viewers are added and removed once`() {
        val playerUuid = UUID.randomUUID()
        val guide = npcs.viewerNpc(name = "guide", location = SPAWN)

        assertTrue(guide.addViewer(playerUuid))
        assertFalse(guide.addViewer(playerUuid))
        val snapshot = guide.viewers

        assertTrue(guide.removeViewer(playerUuid))
        assertFalse(guide.removeViewer(playerUuid))
        assertEquals(setOf(playerUuid), snapshot)
        assertTrue(guide.viewers.isEmpty())
    }

    @Test
    fun `the first viewers are copied`() {
        val playerUuid = UUID.randomUUID()
        val viewers = HashSet(setOf(playerUuid))
        val guide = npcs.viewerNpc(name = "guide", location = SPAWN, viewers = viewers)

        viewers.clear()

        assertEquals(setOf(playerUuid), guide.viewers)
    }

    private companion object {
        val SHOP_ID = npcPropertyKey<String>(Key.key("shop", "id"))
        val STOCK = npcPropertyKey<Int>(Key.key("shop", "stock"))
    }
}
