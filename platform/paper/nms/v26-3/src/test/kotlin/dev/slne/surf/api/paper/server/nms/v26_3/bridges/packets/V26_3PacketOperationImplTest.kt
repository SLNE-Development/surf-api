package dev.slne.surf.api.paper.server.nms.v26_3.bridges.packets

import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import org.bukkit.entity.Player
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Suppress("ClassName")
class V26_3PacketOperationImplTest {

    private val trace = ArrayList<String>()
    private val player = Proxy.newProxyInstance(
        Player::class.java.classLoader,
        arrayOf(Player::class.java),
    ) { _, _, _ -> null } as Player

    private fun step(name: String): PacketOperation {
        return V26_3PacketOperationImpl.task { trace += name }
    }

    private fun stepsOf(operation: PacketOperation): List<String> {
        trace.clear()
        (operation as V26_3PacketOperationImpl).collectPackets(player)

        return trace.toList()
    }

    @Test
    fun `plus leaves the receiver and the operand unchanged`() {
        val first = step("first")
        val second = step("second")

        val sum = first + second

        assertEquals(listOf("first"), stepsOf(first))
        assertEquals(listOf("second"), stepsOf(second))
        assertEquals(listOf("first", "second"), stepsOf(sum))
    }

    @Test
    fun `plus returns an operation that runs the receiver before the operand`() {
        val sum = step("first") + step("second") + step("third")

        assertEquals(listOf("first", "second", "third"), stepsOf(sum))
    }

    @Test
    fun `plus on an empty operation leaves that operation empty`() {
        val empty = V26_3PacketOperationImpl.empty()

        val sum = empty + step("first")

        assertTrue(empty.isEmpty())
        assertFalse(sum.isEmpty())
        assertEquals(listOf("first"), stepsOf(sum))
    }

    @Test
    fun `plusAssign appends to the receiver and leaves the operand unchanged`() {
        val receiver = step("first")
        val operand = step("second")

        receiver += operand

        assertEquals(listOf("first", "second"), stepsOf(receiver))
        assertEquals(listOf("second"), stepsOf(operand))
    }

    @Test
    fun `plusAssign of a step turns an empty operation into a non-empty one`() {
        val receiver = V26_3PacketOperationImpl.empty()

        receiver += step("first")

        assertFalse(receiver.isEmpty())
        assertEquals(listOf("first"), stepsOf(receiver))
    }

    @Test
    fun `plusAssign of an empty operation keeps an empty operation empty`() {
        val receiver = V26_3PacketOperationImpl.empty()

        receiver += V26_3PacketOperationImpl.empty()

        assertTrue(receiver.isEmpty())
    }

    @Test
    fun `plus of two empty operations is empty`() {
        val sum = V26_3PacketOperationImpl.empty() + V26_3PacketOperationImpl.empty()

        assertTrue(sum.isEmpty())
    }
}
