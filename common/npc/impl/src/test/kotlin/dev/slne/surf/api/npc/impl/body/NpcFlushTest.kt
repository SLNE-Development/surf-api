package dev.slne.surf.api.npc.impl.body

import dev.slne.surf.api.npc.*
import dev.slne.surf.api.npc.impl.*
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random
import kotlin.test.*

class NpcFlushTest {

    private val platform = FakeNpcPlatform()
    private val bodies = NpcBodies(platform)
    private val npcs = OwnedNpcs(owner = "shop", bodies = bodies)

    @Test
    fun `an npc in a loaded chunk gets a body that shows its state`() {
        platform.load(SPAWN)

        val npc = keeper { scale = 2.0 }
        platform.runTasks()

        val body = platform.liveBodies.single()
        assertSame(npc, body.npc)
        assertEquals(npc.state, body.shown)
        assertNoViolations()
    }

    @Test
    fun `an npc appears when its chunk loads`() {
        keeper()
        platform.runTasks()
        assertTrue(platform.spawned.isEmpty())

        platform.load(SPAWN, bodies)
        platform.runTasks()

        assertEquals(1, platform.liveBodies.size)
        assertNoViolations()
    }

    @Test
    fun `a chunk that loads after the first flush read it is not missed`() {
        loadAfterNextChunkRead()

        keeper()
        platform.runTasks()

        assertEquals(1, platform.liveBodies.size)
        assertEquals(1, platform.spawned.size)
        assertNoViolations()
    }

    @Test
    fun `a chunk that loads while a flush runs during the creation is not missed`() {
        platform.isTaskRunAtOnce = true
        loadAfterNextChunkRead()

        keeper()

        assertEquals(1, platform.liveBodies.size)
        assertNoViolations()
    }

    @Test
    fun `ten changes before a flush cause one apply with only the differences`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()

        npc.scale = 2.0
        npc.pose = NpcPose.SNEAKING
        npc.pose = NpcPose.SLEEPING
        npc.nameTag = Component.text("one")
        npc.nameTag = Component.text("two")
        npc.platformEquipment.helmet = FakeItem("cap")
        npc[SHOP_ID] = "main"
        npc.hasNameTagBackground = true
        npc.teleport(SPAWN.copy(yaw = 90f))
        npc.scale = 1.0

        assertEquals(1, platform.pendingTasks)
        platform.runTasks()

        val change = platform.liveBodies.single().changes.single()
        assertTrue(change.isPoseChanged)
        assertTrue(change.isNameTagChanged)
        assertTrue(change.isNameTagBackgroundChanged)
        assertTrue(change.isRotationChanged)
        assertEquals(listOf(NpcEquipmentSlot.HELMET), change.changedSlots)
        assertFalse(change.isScaleChanged)
        assertFalse(change.isPositionChanged)
        assertFalse(change.isSkinChanged)
        assertFalse(change.isHiddenSkinPartsChanged)
        assertFalse(change.isVisibilityChanged)
        assertEquals(npc.state, change.state)
        assertNoViolations()
    }

    @Test
    fun `a new position replaces the body`() {
        platform.load(SPAWN)
        platform.load(ELSEWHERE)
        val npc = keeper()
        platform.runTasks()
        val old = platform.liveBodies.single()

        npc.teleport(ELSEWHERE)
        platform.runTasks()

        assertTrue(old.isRemoved)
        assertEquals(ELSEWHERE, platform.liveBodies.single().shown.location)
        assertNoViolations()
    }

    @Test
    fun `a hidden npc has no body and gets a new one when shown`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()

        npc.isVisible = false
        platform.runTasks()
        assertTrue(platform.liveBodies.isEmpty())

        npc.isVisible = true
        platform.runTasks()

        assertEquals(1, platform.liveBodies.size)
        assertEquals(2, platform.spawned.size)
        assertNoViolations()
    }

    @Test
    fun `a deleted npc loses its body and gets no new one`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()

        npc.delete()
        platform.runTasks()
        platform.load(SPAWN, bodies)
        platform.tick(40)

        assertTrue(platform.liveBodies.isEmpty())
        assertEquals(1, platform.spawned.size)
        assertNoViolations()
    }

    @Test
    fun `deleting all npcs removes every body`() {
        platform.load(SPAWN)
        keeper()
        npcs.viewerNpc(name = "guide", location = SPAWN)
        platform.runTasks()

        npcs.deleteAll()
        platform.runTasks()

        assertTrue(platform.liveBodies.isEmpty())
        assertNoViolations()
    }

    @Test
    fun `a write during a flush is flushed after it and never beside it`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()
        platform.duringApply = {
            platform.duringApply = {}
            npc.pose = NpcPose.SLEEPING
            assertEquals(0, platform.pendingTasks)
        }

        npc.scale = 2.0
        platform.runNextTask()
        assertEquals(1, platform.pendingTasks)
        platform.runTasks()

        val body = platform.liveBodies.single()
        assertEquals(2, body.changes.size)
        assertEquals(NpcPose.SLEEPING, body.shown.pose)
        assertNoViolations()
    }

    @Test
    fun `a delete during the spawn removes the body`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.duringSpawn = { npc.delete() }

        platform.runTasks()

        assertEquals(1, platform.spawned.size)
        assertTrue(platform.liveBodies.isEmpty())
        assertNoViolations()
    }

    @Test
    fun `a teleport during the spawn moves the body`() {
        platform.load(SPAWN)
        platform.load(ELSEWHERE)
        val npc = keeper()
        platform.duringSpawn = {
            platform.duringSpawn = {}
            npc.teleport(ELSEWHERE)
        }

        platform.runTasks()

        assertEquals(ELSEWHERE, platform.liveBodies.single().shown.location)
        assertEquals(2, platform.spawned.size)
        assertNoViolations()
    }

    @Test
    fun `a teleport before the spawn spawns on the thread of the new chunk`() {
        platform.load(SPAWN)
        platform.load(ELSEWHERE)

        val npc = keeper()
        npc.teleport(ELSEWHERE)
        platform.runTasks()

        assertEquals(ELSEWHERE, platform.liveBodies.single().shown.location)
        assertEquals(1, platform.spawned.size)
        assertNoViolations()
    }

    @Test
    fun `a gone body is removed on the thread of the location it was spawned at`() {
        val far = SPAWN.copy(x = 320.5)
        platform.load(SPAWN)
        platform.load(ELSEWHERE)
        platform.load(far)
        val npc = keeper()
        platform.runTasks()
        platform.liveBodies.single().vanish()

        npc.teleport(ELSEWHERE)
        npc.teleport(far)
        platform.runTasks()

        assertEquals(far, platform.liveBodies.single().shown.location)
        assertNoViolations()
    }

    @Test
    fun `a gone body is removed after a teleport to a missing world and a delete`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()
        val body = platform.liveBodies.single()
        body.vanish()
        platform.missingWorlds.add(NETHER_SPAWN.worldKey)

        npc.teleport(NETHER_SPAWN)
        npc.delete()
        platform.runTasks()

        assertTrue(body.isRemoved)
        assertNoViolations()
    }

    @Test
    fun `an npc whose body went with its world appears at its latest location`() {
        val far = NETHER_SPAWN.copy(x = 320.5)
        platform.load(SPAWN)
        platform.load(NETHER_SPAWN)
        platform.load(far)
        val npc = keeper()
        platform.runTasks()

        platform.missingWorlds.add(SPAWN.worldKey)
        platform.unload(SPAWN)
        npc.teleport(NETHER_SPAWN)
        npc.teleport(far)
        platform.runTasks()

        assertEquals(far, platform.liveBodies.single().shown.location)
        assertNoViolations()
    }

    @Test
    fun `an npc waits for a world that does not exist yet`() {
        platform.missingWorlds.add(SPAWN.worldKey)
        keeper()
        platform.tick(40)
        assertTrue(platform.spawned.isEmpty())

        platform.missingWorlds.clear()
        platform.load(SPAWN, bodies)
        platform.runTasks()

        assertEquals(1, platform.liveBodies.size)
        assertNoViolations()
    }

    @Test
    fun `a deleted npc of a world that does not exist is forgotten`() {
        platform.missingWorlds.add(SPAWN.worldKey)
        val npc = keeper()
        npc.delete()
        platform.tick(20)

        platform.missingWorlds.clear()
        platform.runRepeatingTasks()

        assertEquals(0, platform.pendingTasks)
        assertTrue(platform.spawned.isEmpty())
    }

    @Test
    fun `a deleted npc whose body went with its world is forgotten`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()

        platform.missingWorlds.add(SPAWN.worldKey)
        platform.unload(SPAWN)
        npc.delete()
        platform.runTasks()

        platform.missingWorlds.clear()
        platform.runRepeatingTasks()

        assertEquals(0, platform.pendingTasks)
        assertNoViolations()
    }

    @Test
    fun `an animation plays on the body and is dropped without one`() {
        val npc = keeper()
        npc.playAnimation(NpcAnimation.HURT)
        platform.load(SPAWN, bodies)
        platform.runTasks()

        npc.playAnimation(NpcAnimation.SWING_MAIN_HAND)
        platform.runTasks()

        assertEquals(listOf(NpcAnimation.SWING_MAIN_HAND), platform.liveBodies.single().animations)
        assertNoViolations()
    }

    @Test
    fun `an animation is dropped for a body that is gone before it plays`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()
        val body = platform.liveBodies.single()

        npc.isVisible = false
        npc.playAnimation(NpcAnimation.HURT)
        platform.runTasks()

        assertTrue(body.animations.isEmpty())
    }

    @Test
    fun `many threads end with one matching body or none for every npc`() {
        val locations = List(4) { SPAWN.copy(x = it * 160 + 0.5) }
        for (location in locations.take(3)) {
            platform.load(location)
        }
        val created = List(6) { index ->
            if (index % 2 == 0) {
                npcs.globalNpc(name = "npc-$index", location = locations[0]) as ManagedNpc
            } else {
                npcs.viewerNpc(name = "npc-$index", location = locations[0]) as ManagedNpc
            }
        }

        val executor = Executors.newFixedThreadPool(12)
        val isWriting = AtomicBoolean(true)
        val regions = List(4) {
            executor.submit {
                while (isWriting.get()) {
                    if (!platform.runNextTask()) {
                        Thread.yield()
                    }
                }
            }
        }
        val writers = List(8) { writer ->
            executor.submit {
                val random = Random(writer)

                repeat(2_000) { write ->
                    if (writer == 0 && write == 1_000) {
                        platform.load(locations[3], bodies)
                    }
                    change(created[random.nextInt(created.size)], locations, random)
                }
            }
        }

        try {
            for (writer in writers) {
                writer.get()
            }
            isWriting.set(false)
            for (region in regions) {
                region.get()
            }
        } finally {
            isWriting.set(false)
            executor.shutdown()
        }
        platform.runTasks()

        val expected = created.filter { !it.isDeleted && it.isVisible }
        val deletedNames = created
            .filter { it.isDeleted }
            .map { it.name }
            .toSet()
        assertEquals(DELETABLE, deletedNames)
        assertEquals(expected.size, platform.liveBodies.size)
        for (npc in expected) {
            assertEquals(npc.state, platform.liveBodies.single { it.npc === npc }.shown)
        }
        assertNoViolations()
    }

    private fun change(npc: ManagedNpc, locations: List<NpcLocation>, random: Random) {
        when (random.nextInt(100)) {
            0 -> {
                if (npc.name in DELETABLE) {
                    npc.delete()
                }
            }
            in 1..30 -> npc.teleport(locations[random.nextInt(locations.size)])
            in 31..40 -> npc.isVisible = random.nextInt(4) != 0
            in 41..45 -> npc.playAnimation(NpcAnimation.HURT)
            else -> npc.update {
                scale = 1.0 + random.nextInt(4)
                this[SHOP_ID] = "shop-${random.nextInt(9)}"
            }
        }
    }

    private fun loadAfterNextChunkRead() {
        platform.afterChunkRead = {
            platform.afterChunkRead = {}
            platform.load(SPAWN, bodies)
        }
    }

    private fun keeper(configure: NpcBuilder.() -> Unit = {}): ManagedNpc {
        val npc = npcs.globalNpc(name = "keeper", location = SPAWN, configure = configure)

        return npc as ManagedNpc
    }

    private fun assertNoViolations() {
        assertEquals(emptyList(), platform.violations.toList())
    }

    private companion object {
        val SHOP_ID = npcPropertyKey<String>(Key.key("shop", "id"))
        val ELSEWHERE = SPAWN.copy(x = 160.5)
        val NETHER_SPAWN = SPAWN.copy(worldKey = Key.key("the_nether"))
        val DELETABLE = setOf("npc-0", "npc-1")
    }
}
