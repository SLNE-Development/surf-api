package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcPose
import dev.slne.surf.api.npc.NpcRotationType
import java.util.*
import java.util.concurrent.CyclicBarrier
import kotlin.concurrent.thread
import kotlin.math.*
import kotlin.random.Random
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

    @Test
    fun `the own rotation has the pitch that the server keeps`() {
        val steep = turning.copy(location = SPAWN.copy(pitch = 270f))
        sendTowards(yaw = 0.1, state = steep)

        assertEquals(90f, send(offsetX = 0.0, offsetZ = 25.0, state = steep)?.pitch)
    }

    @Test
    fun `random movements give the rotations of a viewer by viewer model`() {
        val random = Random(759)
        val model = RotationModel()
        val viewers = List(6) { RandomViewer(UUID.randomUUID()) }
        var state = turning
        var sends = 0

        repeat(100_000) { step ->
            val viewer = viewers.random(random)
            viewer.move(random)

            when (random.nextInt(60)) {
                0 -> {
                    rotations.markStale(viewer.uuid)
                    model.markStale(viewer.uuid)
                }

                1 -> {
                    rotations.markAllStale()
                    model.markAllStale()
                }

                2 -> {
                    rotations.forget(viewer.uuid)
                    model.forget(viewer.uuid)
                }

                3 -> state = randomState(random)
            }

            val expected = model.rotationToSend(viewer, state)
            val actual = rotations.rotationToSend(
                viewer.uuid,
                state,
                offsetX = viewer.x,
                offsetY = viewer.y,
                offsetZ = viewer.z,
            )

            assertSameRotation(expected, actual, "step $step")
            if (actual != null) {
                sends++
            }
        }

        assertTrue(sends in 1_000..90_000, "$sends sends")
    }

    @Test
    fun `a stale mark during a pass is not lost`() {
        val rounds = 20_000
        val start = CyclicBarrier(2)
        val end = CyclicBarrier(2)
        sendTowards(yaw = 0.1)
        val marker = thread(isDaemon = true) {
            repeat(rounds) {
                start.await()
                rotations.markStale(playerUuid)
                end.await()
            }
        }

        repeat(rounds) { round ->
            start.await()
            val during = sendTowards(yaw = 0.1)
            end.await()
            val after = sendTowards(yaw = 0.1)

            assertTrue(during != null || after != null, "the mark of round $round was lost")
        }

        marker.join()
    }

    private fun randomState(random: Random): NpcState {
        return turning.copy(
            location = SPAWN.copy(
                yaw = random.nextInt(-180, 180).toFloat(),
                pitch = random.nextInt(-90, 90).toFloat(),
            ),
            rotationType = NpcRotationType.entries.random(random),
            pose = if (random.nextInt(4) == 0) NpcPose.SLEEPING else NpcPose.STANDING,
        )
    }

    private fun assertSameRotation(expected: NpcRotation?, actual: NpcRotation?, message: String) {
        if (expected == null || actual == null) {
            assertEquals(expected, actual, message)
            return
        }

        assertEquals(expected.yaw, actual.yaw, absoluteTolerance = 0.001f, message = message)
        assertEquals(expected.pitch, actual.pitch, absoluteTolerance = 0.001f, message = message)
        assertEquals(expected.isTowardsViewer, actual.isTowardsViewer, message)
    }

    /**
     * A viewer at an offset from the eyes of the NPC, who mostly moves little or not at all and
     * sometimes jumps.
     */
    private class RandomViewer(val uuid: UUID) {
        var x = 3.0
        var y = 0.0
        var z = 3.0

        fun move(random: Random) {
            when (random.nextInt(20)) {
                0 -> {
                    x = random.nextDouble(-25.0, 25.0)
                    y = random.nextDouble(-8.0, 8.0)
                    z = random.nextDouble(-25.0, 25.0)
                }

                in 1..8 -> {
                    x += random.nextDouble(-0.05, 0.05)
                    y += random.nextDouble(-0.05, 0.05)
                    z += random.nextDouble(-0.05, 0.05)
                }
            }
        }
    }

    /**
     * What each viewer has to be sent, told with angles in degrees and no packing.
     */
    private class RotationModel {
        private val sent = HashMap<UUID, NpcRotation>()
        private val stale = HashSet<UUID>()

        fun rotationToSend(viewer: RandomViewer, state: NpcState): NpcRotation? {
            val distance = sqrt(viewer.x * viewer.x + viewer.y * viewer.y + viewer.z * viewer.z)
            val isTurning = state.rotationType == NpcRotationType.PER_PLAYER &&
                state.pose != NpcPose.SLEEPING &&
                distance <= 20

            if (!isTurning) {
                sent.remove(viewer.uuid) ?: return null
                stale.remove(viewer.uuid)

                return NpcRotation(
                    yaw = state.location.yaw,
                    pitch = state.location.pitch,
                    isTowardsViewer = false,
                )
            }

            val horizontal = hypot(viewer.x, viewer.z)
            val target = NpcRotation(
                yaw = Math.toDegrees(atan2(-viewer.x, viewer.z)).toFloat(),
                pitch = Math.toDegrees(-atan2(viewer.y, horizontal)).toFloat(),
                isTowardsViewer = true,
            )
            val previous = sent[viewer.uuid]
            if (previous != null && viewer.uuid !in stale && !isFar(previous, target)) return null

            sent[viewer.uuid] = target
            stale.remove(viewer.uuid)

            return target
        }

        fun markStale(viewerUuid: UUID) {
            if (viewerUuid in sent) {
                stale.add(viewerUuid)
            }
        }

        fun markAllStale() {
            stale.addAll(sent.keys)
        }

        fun forget(viewerUuid: UUID) {
            sent.remove(viewerUuid)
            stale.remove(viewerUuid)
        }

        private fun isFar(first: NpcRotation, second: NpcRotation): Boolean {
            return stepsBetween(first.yaw, second.yaw) >= 2 ||
                stepsBetween(first.pitch, second.pitch) >= 2
        }

        private fun stepsBetween(first: Float, second: Float): Int {
            val difference = floor(first * 256 / 360).toInt() - floor(second * 256 / 360).toInt()
            val around = difference.mod(256)

            return min(around, 256 - around)
        }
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
