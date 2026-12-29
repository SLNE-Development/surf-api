package dev.slne.surf.api.paper.server.impl.npc

import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent
import dev.slne.surf.api.npc.NpcPose
import dev.slne.surf.api.npc.NpcRotationType
import dev.slne.surf.api.npc.impl.NpcBody
import dev.slne.surf.api.npc.impl.NpcState
import dev.slne.surf.api.npc.impl.NpcStateChange
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.papermc.paper.event.player.PlayerTrackEntityEvent
import io.papermc.paper.event.player.PlayerUntrackEntityEvent
import org.bukkit.entity.Player
import kotlin.test.*

class PaperNpcRotationTest {

    private val fake = FakeNpcServer()
    private val listener = PaperNpcRotationListener(fake.platform)
    private val bridge = fake.rotationBridge
    private val turning = NpcState(
        location = fake.location.copy(yaw = OWN_YAW),
        rotationType = NpcRotationType.PER_PLAYER,
    )
    private val fixed = turning.copy(rotationType = NpcRotationType.FIXED)

    @AfterTest
    fun tearDown() {
        fake.close()
    }

    @Test
    fun `two players at one npc get different angles`() {
        spawn(turning)
        val south = track(south = 3.0)
        val east = track(east = 3.0)

        fake.runTicks(1)

        assertEquals(2, bridge.sent.size)
        assertEquals(
            mapOf(south to SentRotation(south, 0), east to SentRotation(east, -90)),
            bridge.kept,
        )
    }

    @Test
    fun `a movement sends one update, only to that player and only when the angle changed`() {
        spawn(turning)
        val mover = track(south = 3.0)
        track(east = 3.0)
        fake.runTicks(1)
        bridge.sent.clear()

        fake.runTicks(4)
        assertEquals(emptyList(), bridge.sent)

        fake.stand(mover, east = -3.0)
        fake.stand(mover, south = -3.0)
        fake.stand(mover, east = -3.0)
        fake.runTicks(4)

        assertEquals(listOf(SentRotation(mover, 90)), bridge.sent)
    }

    @Test
    fun `a player who arrives gets an angle and changes nothing for the others`() {
        spawn(turning)
        track(south = 3.0)
        fake.runTicks(1)
        bridge.sent.clear()

        val late = track(east = 3.0)
        fake.runTicks(4)

        assertEquals(listOf(SentRotation(late, -90)), bridge.sent)
    }

    @Test
    fun `an untracked player is forgotten and turned to again when tracking anew`() {
        spawn(turning)
        val player = track(south = 3.0)
        fake.runTicks(1)

        listener.onUntrack(untrackEvent(player))

        assertEquals(emptyMap(), bridge.kept)
        bridge.sent.clear()
        fake.runTicks(4)
        assertEquals(emptyList(), bridge.sent)

        listener.onTrack(trackEvent(player))
        fake.runTicks(2)

        assertEquals(listOf(SentRotation(player, 0)), bridge.sent)
    }

    @Test
    fun `a player from whom a listener hid the mannequin again is not turned to`() {
        spawn(turning)
        val player = fake.join()
        fake.stand(player, south = 3.0)
        every { player.canSee(fake.mannequin) } returns false

        listener.onTrack(trackEvent(player))
        fake.runTicks(4)

        assertEquals(emptyList(), bridge.sent)
    }

    @Test
    fun `a mannequin that leaves the world keeps no angle and turns no more`() {
        spawn(turning)
        val player = track(south = 3.0)
        fake.runTicks(1)
        bridge.sent.clear()

        listener.onRemoveFromWorld(removeEvent())
        fake.stand(player, east = 3.0)
        fake.runTicks(4)

        assertEquals(emptyMap(), bridge.kept)
        assertEquals(emptyList(), bridge.sent)
        assertEquals(emptyMap(), fake.platform.rotations)
    }

    @Test
    fun `a refused spawn leaves no rotation behind`() {
        fake.isRefused = { true }

        assertNull(fake.platform.spawn(fake.npc(), turning))
        assertEquals(emptyMap(), fake.platform.rotations)
    }

    @Test
    fun `a new yaw of the npc is followed by the angle two ticks later`() {
        val body = spawn(turning)
        val player = track(south = 3.0)
        fake.runTicks(1)
        bridge.sent.clear()

        val turned = turning.copy(location = fake.location.copy(yaw = 135f))
        body.apply(NpcStateChange(previous = turning, state = turned))

        fake.runTicks(1)
        assertEquals(emptyList(), bridge.sent)

        fake.runTicks(1)
        assertEquals(listOf(SentRotation(player, 0)), bridge.sent)
        verify { fake.mannequin.setRotation(135f, 0f) }
    }

    @Test
    fun `a new yaw and a start of turning at once is followed by the angle again`() {
        val body = spawn(fixed)
        val player = track(south = 3.0)

        val turned = turning.copy(location = fake.location.copy(yaw = 135f))
        body.apply(NpcStateChange(previous = fixed, state = turned))
        fake.runTicks(2)

        assertEquals(listOf(SentRotation(player, 0), SentRotation(player, 0)), bridge.sent)
    }

    @Test
    fun `an npc that starts turning faces the players who already track it`() {
        val body = spawn(fixed)
        val player = track(south = 3.0)
        fake.runTicks(4)
        assertEquals(emptyList(), bridge.sent)

        body.apply(NpcStateChange(previous = fixed, state = turning))
        fake.runTicks(1)

        assertEquals(listOf(SentRotation(player, 0)), bridge.sent)
    }

    @Test
    fun `an npc that stops turning gives its own rotation back and runs no task`() {
        val body = spawn(turning)
        val player = track(south = 3.0)
        fake.runTicks(1)
        bridge.sent.clear()

        body.apply(NpcStateChange(previous = turning, state = fixed))

        assertEquals(listOf(SentRotation(player, OWN_YAW.toInt())), bridge.sent)
        assertEquals(emptyMap(), bridge.kept)

        fake.stand(player, east = 3.0)
        fake.runTicks(4)
        assertEquals(1, bridge.sent.size)
    }

    @Test
    fun `a sleeping npc keeps its own rotation`() {
        val body = spawn(turning)
        val player = track(south = 3.0)
        fake.runTicks(1)
        bridge.sent.clear()

        val sleeping = turning.copy(pose = NpcPose.SLEEPING)
        body.apply(NpcStateChange(previous = turning, state = sleeping))
        fake.runTicks(4)

        assertEquals(listOf(SentRotation(player, OWN_YAW.toInt())), bridge.sent)
        assertEquals(emptyMap(), bridge.kept)
    }

    @Test
    fun `a player of another region is skipped`() {
        spawn(turning)
        val elsewhere = track(south = 3.0)
        every { fake.server.isOwnedByCurrentRegion(elsewhere) } returns false

        fake.runTicks(4)

        assertEquals(emptyList(), bridge.sent)
    }

    private fun spawn(state: NpcState): NpcBody {
        return assertNotNull(fake.platform.spawn(fake.npc(), state))
    }

    private fun track(east: Double = 0.0, south: Double = 0.0): Player {
        val player = fake.join()
        fake.stand(player, east = east, south = south)
        listener.onTrack(trackEvent(player))

        return player
    }

    private fun trackEvent(player: Player): PlayerTrackEntityEvent {
        val event = mockk<PlayerTrackEntityEvent>()
        every { event.player } returns player
        every { event.entity } returns fake.mannequin

        return event
    }

    private fun untrackEvent(player: Player): PlayerUntrackEntityEvent {
        val event = mockk<PlayerUntrackEntityEvent>()
        every { event.player } returns player
        every { event.entity } returns fake.mannequin

        return event
    }

    private fun removeEvent(): EntityRemoveFromWorldEvent {
        val event = mockk<EntityRemoveFromWorldEvent>()
        every { event.entity } returns fake.mannequin

        return event
    }

    private companion object {
        const val OWN_YAW = 45f
    }
}
