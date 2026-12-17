package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.event.SurfEventPriority
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.SystemChatPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.NmsServerboundPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.SignUpdatePacket
import io.mockk.mockk
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@OptIn(NmsUseWithCaution::class)
class PacketHandlerDiscoveryTest {

    private val registry = PacketHandlerRegistry(DiscoveryWrapping())
    private val discovery = PacketHandlerDiscovery(
        registry = registry,
        rawPacketDirection = { packetClass ->
            PacketDirection.SERVERBOUND.takeIf { packetClass == RawSignPacket::class.java }
        },
    )
    private val pluginDiscovery = PacketHandlerDiscovery(
        registry = registry,
        rawPacketDirection = null,
    )
    private val owner = Any()
    private val calls = ArrayList<String>()

    @Test
    fun `a public and a private handler of a non-public class are invoked`() {
        discovery.register(owner, PrivateHandlers(calls))

        serverbound(RawSignPacket())

        assertEquals(listOf("public", "private"), calls)
    }

    @Test
    fun `the direction follows the wrapper type`() {
        discovery.register(owner, ClientboundHandler(calls))

        clientbound(RawChatPacket())
        serverbound(RawSignPacket())

        assertEquals(listOf("chat"), calls)
    }

    @Test
    fun `the packet type comes from the upper bound of a wildcard`() {
        discovery.register(owner, WildcardHandler(calls))

        serverbound(RawSignPacket())

        assertEquals(listOf("wildcard"), calls)
    }

    @Test
    fun `a handler declared in a superclass is registered`() {
        discovery.register(owner, InheritingHandlers(calls))

        serverbound(RawSignPacket())

        assertEquals(listOf("base", "child"), calls)
    }

    @Test
    fun `priority and ignoreCancelled are read from the annotation`() {
        discovery.register(owner, AnnotatedOrder(calls))

        assertNull(serverbound(RawSignPacket()))
        assertEquals(listOf("lowest", "high sees true"), calls)
    }

    @Test
    fun `a raw handler is registered on the raw path and reads its direction there`() {
        discovery.register(owner, RawHandler(calls))

        serverbound(RawSignPacket())

        assertEquals(listOf("raw"), calls)
    }

    @Test
    fun `closing the subscription removes every handler of the object`() {
        val subscription = discovery.register(owner, PrivateHandlers(calls))

        subscription.close()
        serverbound(RawSignPacket())

        assertEquals(emptyList(), calls)
    }

    @Test
    fun `an object with an invalid method registers none of its handlers`() {
        assertFailsWith<IllegalArgumentException> {
            discovery.register(owner, OneValidOneInvalid(calls))
        }

        serverbound(RawSignPacket())

        assertEquals(emptyList(), calls)
    }

    @Test
    fun `an object without handler methods is rejected`() {
        assertRejected(
            NoHandlers(),
            "No @PacketHandler methods found on ${NoHandlers::class.java.name}",
        )
    }

    @Test
    fun `a star projection is rejected and names the method`() {
        assertRejected(
            StarHandler(),
            "Packet handler ${StarHandler::class.java.name}#on must name a serverbound or " +
                "clientbound packet type in its PacketEvent, not java.lang.Object",
        )
    }

    @Test
    fun `NmsPacket is rejected and names the method`() {
        assertRejected(
            GenericHandler(),
            "Packet handler ${GenericHandler::class.java.name}#on must name a serverbound or " +
                "clientbound packet type in its PacketEvent, not ${NmsPacket::class.java.name}",
        )
    }

    @Test
    fun `a handler with two parameters is rejected`() {
        assertRejected(
            TwoParameters(),
            "Packet handler ${TwoParameters::class.java.name}#on must take exactly one " +
                "PacketEvent parameter",
        )
    }

    @Test
    fun `a handler with another parameter type is rejected`() {
        assertRejected(
            WrongParameter(),
            "Packet handler ${WrongParameter::class.java.name}#on must take exactly one " +
                "PacketEvent parameter",
        )
    }

    @Test
    fun `a handler that returns a value is rejected`() {
        assertRejected(
            ReturnsValue(),
            "Packet handler ${ReturnsValue::class.java.name}#on must return Unit",
        )
    }

    @Test
    fun `a suspend handler is rejected`() {
        assertRejected(
            SuspendHandler(),
            "Packet handler ${SuspendHandler::class.java.name}#on must not be suspend",
        )
    }

    @Test
    fun `a JvmStatic handler is rejected`() {
        assertRejected(
            StaticHandler,
            "Packet handler ${StaticHandler::class.java.name}#on must not be static",
        )
    }

    @Test
    fun `a raw handler is rejected on the plugin path`() {
        assertRejected(
            RawHandler(calls),
            "Packet handler ${RawHandler::class.java.name}#on takes a RawPacketEvent, " +
                "which only surf-api registers",
            discovery = pluginDiscovery,
        )
    }

    @Test
    fun `a type variable is rejected and names the variable`() {
        assertRejected(
            TypeVariableHandlers<SignUpdatePacket>(),
            "Packet handler ${TypeVariableHandlers::class.java.name}#on must name a " +
                "serverbound or clientbound packet type in its PacketEvent, not T",
        )
    }

    @Test
    fun `a raw handler whose packet type has no direction is rejected`() {
        assertRejected(
            UnknownRawHandler(),
            "Packet handler ${UnknownRawHandler::class.java.name}#on takes a RawPacketEvent " +
                "for ${RawChatPacket::class.java.name}, " +
                "which is neither serverbound nor clientbound",
        )
    }

    private fun assertRejected(
        bean: Any,
        message: String,
        discovery: PacketHandlerDiscovery = this.discovery,
    ) {
        val failure = assertFailsWith<IllegalArgumentException> {
            discovery.register(owner, bean)
        }

        assertEquals(message, failure.message)
    }

    private fun serverbound(packet: Any): Any? {
        return registry.dispatch(
            direction = PacketDirection.SERVERBOUND,
            packet = packet,
            serverPlayer = null,
            player = null,
        )
    }

    private fun clientbound(packet: Any): Any? {
        return registry.dispatch(
            direction = PacketDirection.CLIENTBOUND,
            packet = packet,
            serverPlayer = null,
            player = null,
        )
    }
}

private class RawSignPacket

private class RawChatPacket

@OptIn(NmsUseWithCaution::class)
private class DiscoveryWrapping : PacketWrapping {
    private val raws = IdentityHashMap<NmsPacket, Any>()

    override fun wrapperType(
        direction: PacketDirection,
        packetClass: Class<*>,
    ): Class<out NmsPacket>? {
        return when (packetClass) {
            RawSignPacket::class.java -> SignUpdatePacket::class.java
            RawChatPacket::class.java -> SystemChatPacket::class.java
            else -> null
        }
    }

    override fun wrap(direction: PacketDirection, packet: Any): NmsPacket? {
        val wrapper: NmsPacket = when (packet) {
            is RawSignPacket -> mockk<SignUpdatePacket>()
            is RawChatPacket -> mockk<SystemChatPacket>()
            else -> return null
        }

        raws[wrapper] = packet

        return wrapper
    }

    override fun unwrap(wrapper: NmsPacket): Any {
        return raws.getValue(wrapper)
    }

    override fun rawPacketDirection(packetClass: Class<*>): PacketDirection? {
        return PacketDirection.SERVERBOUND.takeIf { packetClass == RawSignPacket::class.java }
    }
}

@OptIn(NmsUseWithCaution::class)
private class PrivateHandlers(private val calls: MutableList<String>) {

    @PacketHandler
    fun onPublic(event: PacketEvent<SignUpdatePacket>) {
        calls += "public"
    }

    @PacketHandler(priority = SurfEventPriority.HIGH)
    private fun onPrivate(event: PacketEvent<SignUpdatePacket>) {
        calls += "private"
    }
}

@OptIn(NmsUseWithCaution::class)
private class ClientboundHandler(private val calls: MutableList<String>) {

    @PacketHandler
    fun on(event: PacketEvent<SystemChatPacket>) {
        calls += "chat"
    }
}

@OptIn(NmsUseWithCaution::class)
private class WildcardHandler(private val calls: MutableList<String>) {

    @PacketHandler
    fun on(event: PacketEvent<out SignUpdatePacket>) {
        calls += "wildcard"
    }
}

@OptIn(NmsUseWithCaution::class)
private open class BaseHandlers(protected val calls: MutableList<String>) {

    @PacketHandler
    fun onBase(event: PacketEvent<NmsServerboundPacket>) {
        calls += "base"
    }
}

@OptIn(NmsUseWithCaution::class)
private class InheritingHandlers(calls: MutableList<String>) : BaseHandlers(calls) {

    @PacketHandler(priority = SurfEventPriority.HIGH)
    fun onChild(event: PacketEvent<SignUpdatePacket>) {
        calls += "child"
    }
}

@OptIn(NmsUseWithCaution::class)
private class AnnotatedOrder(private val calls: MutableList<String>) {

    @PacketHandler(priority = SurfEventPriority.HIGH, ignoreCancelled = false)
    fun onHigh(event: PacketEvent<SignUpdatePacket>) {
        calls += "high sees ${event.isCancelled}"
    }

    @PacketHandler(priority = SurfEventPriority.LOWEST)
    fun onLowest(event: PacketEvent<SignUpdatePacket>) {
        calls += "lowest"
        event.isCancelled = true
    }

    @PacketHandler(priority = SurfEventPriority.NORMAL)
    fun onNormal(event: PacketEvent<SignUpdatePacket>) {
        calls += "normal skipped"
    }
}

@OptIn(NmsUseWithCaution::class)
private class RawHandler(private val calls: MutableList<String>) {

    @PacketHandler
    fun on(event: RawPacketEvent<RawSignPacket>) {
        calls += "raw"
    }
}

@OptIn(NmsUseWithCaution::class)
private class UnknownRawHandler {

    @PacketHandler
    fun on(event: RawPacketEvent<RawChatPacket>) {
    }
}

@OptIn(NmsUseWithCaution::class)
private class OneValidOneInvalid(private val calls: MutableList<String>) {

    @PacketHandler
    fun onValid(event: PacketEvent<SignUpdatePacket>) {
        calls += "valid"
    }

    @PacketHandler
    fun onInvalid(event: PacketEvent<NmsPacket>) {
        calls += "invalid"
    }
}

private class NoHandlers

@OptIn(NmsUseWithCaution::class)
private class StarHandler {

    @PacketHandler
    fun on(event: PacketEvent<*>) {
    }
}

@OptIn(NmsUseWithCaution::class)
private class GenericHandler {

    @PacketHandler
    fun on(event: PacketEvent<NmsPacket>) {
    }
}

@OptIn(NmsUseWithCaution::class)
private class TypeVariableHandlers<T : NmsServerboundPacket> {

    @PacketHandler
    fun on(event: PacketEvent<T>) {
    }
}

@OptIn(NmsUseWithCaution::class)
private class TwoParameters {

    @PacketHandler
    fun on(event: PacketEvent<SignUpdatePacket>, other: String) {
    }
}

@OptIn(NmsUseWithCaution::class)
private class WrongParameter {

    @PacketHandler
    fun on(event: String) {
    }
}

@OptIn(NmsUseWithCaution::class)
private class ReturnsValue {

    @PacketHandler
    fun on(event: PacketEvent<SignUpdatePacket>): Boolean {
        return true
    }
}

@OptIn(NmsUseWithCaution::class)
private class SuspendHandler {

    @PacketHandler
    suspend fun on(event: PacketEvent<SignUpdatePacket>) {
    }
}

@OptIn(NmsUseWithCaution::class)
private object StaticHandler {

    @JvmStatic
    @PacketHandler
    fun on(event: PacketEvent<SignUpdatePacket>) {
    }
}
