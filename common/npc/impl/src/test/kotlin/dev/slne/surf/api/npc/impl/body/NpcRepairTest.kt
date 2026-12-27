package dev.slne.surf.api.npc.impl.body

import dev.slne.surf.api.npc.NpcPose
import dev.slne.surf.api.npc.impl.*
import java.util.*
import kotlin.test.*

class NpcRepairTest {

    private val platform = FakeNpcPlatform()
    private val bodies = NpcBodies(platform)
    private val npcs = OwnedNpcs(owner = "shop", bodies = bodies)
    private val viewerUuid = UUID.randomUUID()

    @Test
    fun `the repair starts with the first npc and runs every 20 ticks`() {
        assertTrue(platform.repairPeriods.isEmpty())
        platform.load(SPAWN)

        keeper()
        npcs.globalNpc(name = "neighbour", location = SPAWN)
        platform.runTasks()

        assertEquals(listOf(20), platform.repairPeriods.toList())
    }

    @Test
    fun `the repair leaves an intact body alone`() {
        platform.load(SPAWN)
        keeper()
        platform.runTasks()

        platform.tick(40)

        val body = platform.liveBodies.single()
        assertTrue(body.changes.isEmpty())
        assertEquals(1, platform.spawned.size)
    }

    @Test
    fun `the repair schedules no flush beside a pending one`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()
        npc.pose = NpcPose.SLEEPING

        platform.runRepeatingTasks()

        assertEquals(1, platform.pendingTasks)
    }

    @Test
    fun `the repair schedules no flush beside a running one`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()
        platform.duringApply = {
            platform.duringApply = {}
            platform.runRepeatingTasks()
            assertEquals(0, platform.pendingTasks)
        }

        npc.pose = NpcPose.SLEEPING
        platform.runTasks()

        assertEquals(1, platform.liveBodies.single().changes.size)
        assertEquals(emptyList(), platform.violations.toList())
    }

    @Test
    fun `a body removed or moved by others is replaced`() {
        platform.load(SPAWN)
        keeper()
        platform.runTasks()

        platform.liveBodies.single().vanish()
        platform.tick(20)
        assertEquals(1, platform.liveBodies.count { it.isIntact })

        val moved = platform.liveBodies.single()
        moved.isMoved = true
        platform.tick(20)

        assertTrue(moved.isRemoved)
        assertTrue(platform.liveBodies.single().isIntact)
        assertEquals(3, platform.spawned.size)
        assertEquals(emptyList(), platform.violations.toList())
    }

    @Test
    fun `a retired body only marks its npc`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()
        val body = platform.liveBodies.single()
        npc.pose = NpcPose.SLEEPING

        body.vanish()
        platform.runTasks()

        assertFalse(body.isRemoved)
        assertEquals(1, platform.spawnAttempts.get())

        platform.tick(20)

        assertTrue(body.isRemoved)
        assertEquals(npc.state, platform.liveBodies.single().shown)
        assertEquals(emptyList(), platform.violations.toList())
    }

    @Test
    fun `a flush that cannot be scheduled is repaired`() {
        platform.load(SPAWN)
        platform.isSchedulingBroken = true

        keeper()
        platform.isSchedulingBroken = false
        platform.tick(20)

        assertEquals(1, platform.liveBodies.size)
    }

    @Test
    fun `a deleted npc with a moved body loses it after its flush could not be scheduled`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()
        val body = platform.liveBodies.single()
        body.isMoved = true

        platform.isSchedulingBroken = true
        npc.delete()
        platform.isSchedulingBroken = false
        platform.tick(20)

        assertTrue(body.isRemoved)
        assertEquals(emptyList(), platform.violations.toList())
    }

    @Test
    fun `a deleted npc with an unreadable body loses it after its flush was refused`() {
        platform.load(SPAWN)
        val npc = keeper()
        platform.runTasks()
        val body = platform.liveBodies.single()
        body.vanish()
        body.isUnreadable = true
        platform.missingWorlds.add(SPAWN.worldKey)

        npc.delete()
        body.isUnreadable = false
        platform.missingWorlds.clear()
        platform.tick(20)

        assertTrue(body.isRemoved)
        assertEquals(emptyList(), platform.violations.toList())
    }

    @Test
    fun `the repair checks the other npcs when one fails`() {
        platform.load(SPAWN)
        keeper()
        npcs.globalNpc(name = "neighbour", location = SPAWN)
        platform.runTasks()
        for (body in platform.liveBodies) {
            body.isUnreadable = true
        }

        val failures = CapturedLog.warningsDuring { platform.runRepeatingTasks() }

        assertEquals(2, failures.size)
    }

    @Test
    fun `an unload and reload within the same tick ends with one body that has the viewers`() {
        assertReloadEndsWithOneBody(ticksBetween = 0, hasPendingFlush = false)
    }

    @Test
    fun `an unload and reload a few ticks apart ends with one body that has the viewers`() {
        assertReloadEndsWithOneBody(ticksBetween = 5, hasPendingFlush = false)
    }

    @Test
    fun `an unload that retires a pending flush ends with one body that has the viewers`() {
        assertReloadEndsWithOneBody(ticksBetween = 0, hasPendingFlush = true)
    }

    @Test
    fun `a refused spawn is logged once and repaired`() {
        platform.isSpawnRefused = true
        platform.load(SPAWN)

        val warnings = CapturedLog.warningsDuring {
            keeper()
            platform.tick(100)
        }

        assertTrue(platform.spawnAttempts.get() >= 5)
        val warning = warnings.single()
        assertContains(warning, "keeper")
        assertContains(warning, "shop")

        platform.isSpawnRefused = false
        platform.tick(20)

        assertEquals(1, platform.liveBodies.size)
    }

    private fun assertReloadEndsWithOneBody(ticksBetween: Int, hasPendingFlush: Boolean) {
        platform.load(SPAWN)
        val npc = npcs.viewerNpc(
            name = "guide",
            location = SPAWN,
            viewers = setOf(viewerUuid),
        ) as ManagedNpc
        platform.runTasks()
        val old = platform.liveBodies.single()
        if (hasPendingFlush) {
            npc.pose = NpcPose.SLEEPING
        }

        platform.unload(SPAWN)
        platform.tick(ticksBetween)
        platform.load(SPAWN, bodies)
        platform.runTasks()

        val body = platform.liveBodies.single()
        assertNotSame(old, body)
        assertTrue(old.isRemoved)
        assertEquals(setOf(viewerUuid), body.shown.viewers)
        assertEquals(npc.state, body.shown)
        assertEquals(emptyList(), platform.violations.toList())
    }

    private fun keeper(): ManagedNpc {
        return npcs.globalNpc(name = "keeper", location = SPAWN) as ManagedNpc
    }
}
