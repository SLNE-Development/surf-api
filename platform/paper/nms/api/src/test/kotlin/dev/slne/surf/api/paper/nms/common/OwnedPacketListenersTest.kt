package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.nms.listener.onServerbound
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.SignUpdatePacket
import io.mockk.mockk
import java.util.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(NmsUseWithCaution::class)
class OwnedPacketListenersTest {

    private val wrapping = OwnedWrapping()
    private val registry = PacketHandlerRegistry(wrapping)
    private val plugin = OwnedPacketListeners(
        name = "plugin",
        registry = registry,
        discovery = PacketHandlerDiscovery(registry, rawPacketDirection = null),
    )
    private val surfApi = OwnedPacketListeners(
        name = "surf-api",
        registry = registry,
        discovery = PacketHandlerDiscovery(
            registry,
            rawPacketDirection = wrapping::rawPacketDirection,
        ),
    )
    private val calls = ArrayList<String>()

    @Test
    fun `handlers of beans and lambdas are registered and gone after the close`() {
        plugin.registerBeans(listOf(OwnedBean(calls)))
        plugin.onServerbound<SignUpdatePacket> { calls += "lambda" }

        serverbound()
        assertEquals(listOf("bean", "lambda"), calls)

        assertTrue(plugin.closeAndDrain(5.seconds))
        calls.clear()
        serverbound()

        assertEquals(emptyList(), calls)
    }

    @Test
    fun `a raw handler is rejected for a plugin and accepted for surf-api`() {
        val failure = assertFailsWith<IllegalArgumentException> {
            plugin.registerBeans(listOf(OwnedRawBean(calls)))
        }
        surfApi.registerBeans(listOf(OwnedRawBean(calls)))

        serverbound()

        assertContains(failure.message.orEmpty(), "only surf-api registers")
        assertEquals(listOf("raw"), calls)
    }

    @Test
    fun `closing an owner keeps the handlers of the other`() {
        plugin.onServerbound<SignUpdatePacket> { calls += "plugin" }
        surfApi.registerBeans(listOf(OwnedBean(calls)))

        assertTrue(plugin.closeAndDrain(5.seconds))
        serverbound()

        assertEquals(listOf("bean"), calls)
    }

    @Test
    fun `the close waits for a handler that is running`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        plugin.onServerbound<SignUpdatePacket> {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
        }

        val dispatcher = thread { serverbound() }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        val drained = AtomicBoolean(false)
        val closer = thread {
            drained.set(plugin.closeAndDrain(5.seconds))
            calls += "closed"
        }

        closer.join(200)
        assertEquals(emptyList(), calls)
        release.countDown()
        closer.join(5_000)
        dispatcher.join()

        assertEquals(listOf("closed"), calls)
        assertTrue(drained.get())
    }

    @Test
    fun `the close gives up on a handler that outlasts the timeout`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        plugin.onServerbound<SignUpdatePacket> {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
        }

        val dispatcher = thread { serverbound() }
        assertTrue(entered.await(5, TimeUnit.SECONDS))

        assertFalse(plugin.closeAndDrain(50.milliseconds))

        release.countDown()
        dispatcher.join()
    }

    @Test
    fun `a repeated close waits again for the handler the timed out close left running`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        plugin.onServerbound<SignUpdatePacket> {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
        }

        val dispatcher = thread { serverbound() }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        assertFalse(plugin.closeAndDrain(50.milliseconds))

        assertFalse(plugin.closeAndDrain(50.milliseconds))

        release.countDown()
        dispatcher.join()

        assertTrue(plugin.closeAndDrain(5.seconds))
    }

    @Test
    fun `a closed owner accepts no registration and closes again without effect`() {
        assertTrue(plugin.closeAndDrain(5.seconds))

        assertFailsWith<IllegalStateException> { plugin.onServerbound<SignUpdatePacket> { } }
        assertFailsWith<IllegalStateException> { plugin.registerBeans(listOf(OwnedBean(calls))) }
        assertTrue(plugin.closeAndDrain(5.seconds))
    }

    @Test
    fun `a bean that fails leaves the beans before it registered until the close`() {
        assertFailsWith<IllegalArgumentException> {
            plugin.registerBeans(listOf(OwnedBean(calls), OwnedInvalidBean()))
        }

        serverbound()
        assertEquals(listOf("bean"), calls)

        assertTrue(plugin.closeAndDrain(5.seconds))
        calls.clear()
        serverbound()

        assertEquals(emptyList(), calls)
    }

    private fun serverbound() {
        registry.dispatch(
            direction = PacketDirection.SERVERBOUND,
            packet = OwnedRawSign(),
            serverPlayer = null,
            player = null,
        )
    }
}

private class OwnedRawSign

@OptIn(NmsUseWithCaution::class)
private class OwnedWrapping : PacketWrapping {
    private val raws = IdentityHashMap<NmsPacket, Any>()

    override fun wrapperType(
        direction: PacketDirection,
        packetClass: Class<*>,
    ): Class<out NmsPacket>? {
        return SignUpdatePacket::class.java.takeIf { packetClass == OwnedRawSign::class.java }
    }

    override fun wrap(direction: PacketDirection, packet: Any): NmsPacket? {
        if (packet !is OwnedRawSign) return null

        val wrapper = mockk<SignUpdatePacket>()
        raws[wrapper] = packet

        return wrapper
    }

    override fun unwrap(wrapper: NmsPacket): Any {
        return raws.getValue(wrapper)
    }

    override fun rawPacketDirection(packetClass: Class<*>): PacketDirection? {
        return PacketDirection.SERVERBOUND.takeIf { packetClass == OwnedRawSign::class.java }
    }
}

@OptIn(NmsUseWithCaution::class)
private class OwnedBean(private val calls: MutableList<String>) {

    @PacketHandler
    fun on(event: PacketEvent<SignUpdatePacket>) {
        calls += "bean"
    }
}

@OptIn(NmsUseWithCaution::class)
private class OwnedRawBean(private val calls: MutableList<String>) {

    @PacketHandler
    fun on(event: RawPacketEvent<OwnedRawSign>) {
        calls += "raw"
    }
}

@OptIn(NmsUseWithCaution::class)
private class OwnedInvalidBean {

    @PacketHandler
    fun on(event: PacketEvent<NmsPacket>) {
    }
}
