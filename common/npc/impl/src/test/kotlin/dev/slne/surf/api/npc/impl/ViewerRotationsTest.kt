package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcPose
import dev.slne.surf.api.npc.NpcRotationType
import java.util.*
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.*

class ViewerRotationsTest {

    private val rotations = ViewerRotations()
    private val playerUuid = UUID.randomUUID()
    private val turning = NpcState(
        location = SPAWN.copy(yaw = 45f, pitch = 10f),
        rotationType = NpcRotationType.PER_PLAYER,
    )
    private val own = NpcRotation(yaw = 45f, pitch = 10f, isTowardsViewer = false)

    @Test
    fun `the npc turns towards a viewer`() {
        val rotation = assertNotNull(send(offsetX = -5.0, offsetZ = 0.0))

        assertEquals(90f, rotation.yaw, absoluteTolerance = 0.001f)
        assertEquals(0f, rotation.pitch, absoluteTolerance = 0.001f)
        assertTrue(rotation.isTowardsViewer)
    }

    @Test
    fun `the npc looks up at a viewer above it`() {
        val rotation = assertNotNull(send(offsetX = 0.0, offsetY = 5.0, offsetZ = 5.0))

        assertEquals(0f, rotation.yaw, absoluteTolerance = 0.001f)
        assertEquals(-45f, rotation.pitch, absoluteTolerance = 0.001f)
    }

    @Test
    fun `an unchanged angle sends nothing`() {
        sendTowards(yaw = 0.1)

        assertNull(sendTowards(yaw = 0.1))
    }

    @Test
    fun `a new angle is sent once it differs by 2 of 256 steps`() {
        sendTowards(yaw = 0.1)

        assertNull(sendTowards(yaw = 1.5))
        assertNotNull(sendTowards(yaw = 2.9))
        assertNull(sendTowards(yaw = 2.9))
    }

    @Test
    fun `the steps are counted around the circle`() {
        sendTowards(yaw = 179.9)

        assertNull(sendTowards(yaw = -179.9))
    }

    @Test
    fun `a new pitch alone is sent`() {
        send(offsetX = 0.0, offsetZ = 5.0)

        assertNotNull(send(offsetX = 0.0, offsetY = 1.0, offsetZ = 5.0))
    }

    @Test
    fun `a forgotten angle is sent again`() {
        sendTowards(yaw = 0.1)

        rotations.forget(playerUuid)

        assertNotNull(sendTowards(yaw = 0.1))
    }

    @Test
    fun `a stale angle is sent again once`() {
        sendTowards(yaw = 0.1)

        rotations.markStale(playerUuid)

        assertNotNull(sendTowards(yaw = 0.1))
        assertNull(sendTowards(yaw = 0.1))
    }

    @Test
    fun `every viewer has an angle of its own`() {
        val otherUuid = UUID.randomUUID()
        sendTowards(yaw = 0.1)

        assertNotNull(sendTowards(yaw = 0.1, viewerUuid = otherUuid))
        rotations.markStale(otherUuid)

        assertNull(sendTowards(yaw = 0.1))
        assertNotNull(sendTowards(yaw = 0.1, viewerUuid = otherUuid))
    }

    @Test
    fun `all angles can be marked stale at once`() {
        val otherUuid = UUID.randomUUID()
        sendTowards(yaw = 0.1)
        sendTowards(yaw = 0.1, viewerUuid = otherUuid)

        rotations.markAllStale()

        assertNotNull(sendTowards(yaw = 0.1))
        assertNotNull(sendTowards(yaw = 0.1, viewerUuid = otherUuid))
    }

    @Test
    fun `a viewer who leaves the range gets the rotation of the npc once`() {
        send(offsetX = 0.0, offsetZ = 20.0)

        assertEquals(own, send(offsetX = 0.0, offsetZ = 20.1))
        assertNull(send(offsetX = 0.0, offsetZ = 25.0))
        assertNotNull(send(offsetX = 0.0, offsetZ = 20.0))
    }

    @Test
    fun `a viewer whose angle is close to the rotation of the npc still gets that rotation`() {
        val level = turning.copy(location = SPAWN.copy(yaw = 45f))
        sendTowards(yaw = 45.5, state = level)

        assertEquals(own.copy(pitch = 0f), send(offsetX = 0.0, offsetZ = 30.0, state = level))
    }

    @Test
    fun `the range counts all three directions`() {
        assertNull(send(offsetX = 12.0, offsetY = 12.0, offsetZ = 12.0))
    }

    @Test
    fun `a viewer who was never turned to gets nothing outside the range`() {
        assertNull(send(offsetX = 0.0, offsetZ = 25.0))
    }

    @Test
    fun `a sleeping npc does not turn`() {
        val sleeping = turning.copy(pose = NpcPose.SLEEPING)

        assertNull(sendTowards(yaw = 0.1, state = sleeping))
        sendTowards(yaw = 0.1)

        assertEquals(own, sendTowards(yaw = 0.1, state = sleeping))
        assertNull(sendTowards(yaw = 90.0, state = sleeping))
    }

    @Test
    fun `an npc that stops turning gives its viewers its own rotation back`() {
        val fixed = turning.copy(rotationType = NpcRotationType.FIXED)

        assertNull(sendTowards(yaw = 0.1, state = fixed))
        sendTowards(yaw = 0.1)

        assertEquals(own, sendTowards(yaw = 0.1, state = fixed))
        assertNull(sendTowards(yaw = 0.1, state = fixed))
    }

    private fun send(
        offsetX: Double,
        offsetZ: Double,
        offsetY: Double = 0.0,
        state: NpcState = turning,
        viewerUuid: UUID = playerUuid,
    ): NpcRotation? {
        return rotations.rotationToSend(
            viewerUuid,
            state,
            offsetX = offsetX,
            offsetY = offsetY,
            offsetZ = offsetZ,
        )
    }

    /**
     * Sends for a viewer 5 blocks away in the direction of [yaw].
     */
    private fun sendTowards(
        yaw: Double,
        state: NpcState = turning,
        viewerUuid: UUID = playerUuid,
    ): NpcRotation? {
        val radians = Math.toRadians(yaw)

        return send(
            offsetX = -sin(radians) * 5,
            offsetZ = cos(radians) * 5,
            state = state,
            viewerUuid = viewerUuid,
        )
    }
}
