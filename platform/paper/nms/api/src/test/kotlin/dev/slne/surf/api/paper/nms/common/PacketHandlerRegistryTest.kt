package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.event.SurfEventPriority
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.PacketSubscription
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import io.mockk.mockk
import org.bukkit.entity.Player
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.*

@OptIn(NmsUseWithCaution::class)
class PacketHandlerRegistryTest {

    private val wrapping = FakeWrapping()
    private val registry = PacketHandlerRegistry(wrapping)
    private val owner = Any()
    private val calls = ArrayList<String>()

    @Test
    fun `a handler for a supertype receives every subtype and no sibling`() {
        listen<BaseWrapper> { calls += "base" }
        listen<SignWrapper> { calls += "sign" }

        serverbound(RawSign())
        serverbound(RawRename())

        assertEquals(listOf("base", "sign", "base"), calls)
    }

    @Test
    fun `a raw handler for a supertype receives every subtype`() {
        listenRaw<RawBase> { calls += it.packet.javaClass.simpleName }

        serverbound(RawSign())
        serverbound(RawRename())

        assertEquals(listOf("RawSign", "RawRename"), calls)
    }

    @Test
    fun `a packet without a matching handler builds no wrapper`() {
        listen<RenameWrapper> { calls += "rename" }
        val packet = RawSign()

        assertSame(packet, serverbound(packet))
        assertEquals(0, wrapping.wrapCount)
    }

    @Test
    fun `a packet instance that is not wrapped skips the wrapper handlers only`() {
        listen<SignWrapper> { calls += "wrapper" }
        listenRaw<RawSign> { calls += "raw" }
        val packet = RawSign(NOT_WRAPPED)

        assertSame(packet, serverbound(packet))
        assertEquals(listOf("raw"), calls)
    }

    @Test
    fun `handlers see no player before the connection has one and the player afterwards`() {
        val player = mockk<Player>()
        val seen = ArrayList<Player?>()
        listen<SignWrapper> { seen += it.player }

        serverbound(RawSign(), player = null)
        serverbound(RawSign(), player = player)

        assertEquals(listOf(null, player), seen)
    }

    @Test
    fun `handlers run by priority, then by registration, across raw and wrapper handlers`() {
        listen<SignWrapper>(priority = SurfEventPriority.HIGH) { calls += "wrapper high" }
        listen<SignWrapper> { calls += "wrapper normal 1" }
        listenRaw<RawSign> { calls += "raw normal" }
        listen<SignWrapper> { calls += "wrapper normal 2" }
        listen<SignWrapper>(priority = SurfEventPriority.LOWEST) { calls += "wrapper lowest" }

        serverbound(RawSign())

        assertEquals(
            listOf(
                "wrapper lowest",
                "wrapper normal 1",
                "raw normal",
                "wrapper normal 2",
                "wrapper high",
            ),
            calls,
        )
    }

    @Test
    fun `cancelling and un-cancelling across priorities follows ignoreCancelled`() {
        listen<SignWrapper>(priority = SurfEventPriority.LOW) {
            calls += "low"
            it.isCancelled = true
        }
        listen<SignWrapper>(priority = SurfEventPriority.NORMAL) { calls += "normal skipped" }
        listen<SignWrapper>(priority = SurfEventPriority.HIGH, ignoreCancelled = false) {
            calls += "high sees ${it.isCancelled}"
            it.isCancelled = false
        }
        listen<SignWrapper>(priority = SurfEventPriority.HIGHEST) { calls += "highest" }
        val packet = RawSign()

        assertSame(packet, serverbound(packet))
        assertEquals(listOf("low", "high sees true", "highest"), calls)
    }

    @Test
    fun `a cancelled packet is dropped after the last handler`() {
        listen<SignWrapper>(priority = SurfEventPriority.LOW) { it.isCancelled = true }
        listen<SignWrapper>(priority = SurfEventPriority.HIGH, ignoreCancelled = false) {
            calls += "high"
        }

        assertNull(serverbound(RawSign()))
        assertEquals(listOf("high"), calls)
    }

    @Test
    fun `a monitor handler sees the final state and cannot change it`() {
        listen<SignWrapper>(priority = SurfEventPriority.NORMAL) { it.isCancelled = true }
        listen<SignWrapper>(priority = SurfEventPriority.MONITOR) {
            calls += "monitor sees ${it.isCancelled}"
            it.isCancelled = false
        }

        assertNull(serverbound(RawSign()))
        assertEquals(listOf("monitor sees true"), calls)
    }

    @Test
    fun `a serverbound handler that throws drops the packet and ends the dispatch`() {
        listen<SignWrapper>(priority = SurfEventPriority.LOW) { error("failure") }
        listen<SignWrapper>(priority = SurfEventPriority.NORMAL) { calls += "normal" }
        listen<SignWrapper>(priority = SurfEventPriority.MONITOR) { calls += "monitor" }

        assertNull(serverbound(RawSign()))
        assertEquals(emptyList(), calls)
    }

    @Test
    fun `a clientbound handler that throws is skipped and the dispatch continues`() {
        listen<SignWrapper>(
            direction = PacketDirection.CLIENTBOUND,
            priority = SurfEventPriority.LOW,
        ) { error("failure") }
        listen<SignWrapper>(direction = PacketDirection.CLIENTBOUND) { calls += "normal" }
        val packet = RawSign()

        assertSame(packet, clientbound(packet))
        assertEquals(listOf("normal"), calls)
    }

    @Test
    fun `a failing wrapper type lookup drops a serverbound packet`() {
        listen<SignWrapper> { calls += "sign" }
        wrapping.failsToResolveWrapperType = true

        assertNull(serverbound(RawSign()))
        assertEquals(emptyList(), calls)
    }

    @Test
    fun `a failing wrapper type lookup passes a clientbound packet on`() {
        listen<SignWrapper>(direction = PacketDirection.CLIENTBOUND) { calls += "sign" }
        wrapping.failsToResolveWrapperType = true
        val packet = RawSign()

        assertSame(packet, clientbound(packet))
        assertEquals(emptyList(), calls)
    }

    @Test
    fun `changes to the wrapper reach the packet that is passed on`() {
        listen<SignWrapper> { it.packet.text = "changed" }

        val packet = serverbound(RawSign()) as RawSign

        assertEquals("changed", packet.text)
    }

    @Test
    fun `a raw replacement of the same class is passed on and discards the wrapper`() {
        val replacement = RawSign()
        listenRaw<RawSign>(priority = SurfEventPriority.LOW) { it.packet = replacement }
        listen<SignWrapper> { calls += it.packet.raw.toString() }

        assertSame(replacement, serverbound(RawSign()))
        assertEquals(listOf(replacement.toString()), calls)
    }

    @Test
    fun `a raw replacement of another class fails the handler`() {
        listenRaw<RawBase> { it.packet = RawRename() }

        assertNull(serverbound(RawSign()))
    }

    @Test
    fun `closing a subscription removes the handler and may repeat`() {
        val subscription = listen<SignWrapper> { calls += "sign" }

        subscription.close()
        subscription.close()
        serverbound(RawSign())

        assertEquals(emptyList(), calls)
    }

    @Test
    fun `closing an owner removes its handlers and keeps the others`() {
        val other = Any()
        listen<SignWrapper> { calls += "closed" }
        listen<SignWrapper>(owner = other) { calls += "kept" }

        assertTrue(registry.closeOwner(owner).isDone)
        serverbound(RawSign())

        assertEquals(listOf("kept"), calls)
    }

    @Test
    fun `registering for an owner after its close opens a new admission`() {
        listen<SignWrapper> { calls += "before" }
        registry.closeOwner(owner)
        listen<SignWrapper> { calls += "after" }

        serverbound(RawSign())

        assertEquals(listOf("after"), calls)
    }

    @Test
    fun `closing an owner during a dispatch completes when the handler returns`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        listen<SignWrapper> {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
        }
        val dispatcher = thread { serverbound(RawSign()) }
        assertTrue(entered.await(5, TimeUnit.SECONDS))

        val drained = registry.closeOwner(owner)

        assertFalse(drained.isDone)
        release.countDown()
        drained.get(5, TimeUnit.SECONDS)
        dispatcher.join()
    }

    @Test
    fun `a handler may close its own owner without waiting for itself`() {
        lateinit var drained: CompletableFuture<Unit>
        var isDoneInsideHandler = true
        listen<SignWrapper> {
            drained = registry.closeOwner(owner)
            isDoneInsideHandler = drained.isDone
        }

        serverbound(RawSign())

        assertFalse(isDoneInsideHandler)
        assertTrue(drained.isDone)
    }

    @Test
    fun `registering while packets are dispatched loses no invocation of a stable handler`() {
        val stableCalls = AtomicInteger()
        listen<SignWrapper> { stableCalls.incrementAndGet() }
        val failures = ArrayList<Throwable>()
        val dispatchers = List(4) {
            thread {
                runCatching { repeat(2_000) { serverbound(RawSign()) } }
                    .onFailure { failure -> synchronized(failures) { failures += failure } }
            }
        }
        val registrar = thread { repeat(500) { listen<BaseWrapper> { }.close() } }

        for (dispatcher in dispatchers) {
            dispatcher.join()
        }
        registrar.join()

        assertEquals(emptyList(), failures)
        assertEquals(4 * 2_000, stableCalls.get())
    }

    @Test
    fun `a batch becomes visible as a whole`() {
        var ranFirst = false
        var ranSecond = false
        val violations = AtomicInteger()
        val isStopped = AtomicBoolean()
        val dispatcher = thread {
            while (!isStopped.get()) {
                ranFirst = false
                ranSecond = false
                serverbound(RawSign())

                if (ranFirst != ranSecond) {
                    violations.incrementAndGet()
                }
            }
        }

        repeat(2_000) {
            val subscription = registry.registerAll(owner) {
                add(
                    direction = PacketDirection.SERVERBOUND,
                    packetType = SignWrapper::class.java,
                    priority = SurfEventPriority.LOW,
                    ignoreCancelled = true,
                    handler = { ranFirst = true },
                )
                add(
                    direction = PacketDirection.SERVERBOUND,
                    packetType = SignWrapper::class.java,
                    priority = SurfEventPriority.HIGH,
                    ignoreCancelled = true,
                    handler = { ranSecond = true },
                )
            }

            subscription.close()
        }

        isStopped.set(true)
        dispatcher.join()

        assertEquals(0, violations.get())
    }

    @Test
    fun `closing the subscription of a batch removes every handler of it`() {
        val subscription = registry.registerAll(owner) {
            add(
                direction = PacketDirection.SERVERBOUND,
                packetType = SignWrapper::class.java,
                priority = SurfEventPriority.NORMAL,
                ignoreCancelled = true,
                handler = { calls += "wrapper" },
            )
            addRaw(
                direction = PacketDirection.SERVERBOUND,
                packetType = RawSign::class.java,
                priority = SurfEventPriority.NORMAL,
                ignoreCancelled = true,
                handler = { calls += "raw" },
            )
        }
        listen<SignWrapper> { calls += "other" }

        serverbound(RawSign())
        subscription.close()
        subscription.close()
        serverbound(RawSign())

        assertEquals(listOf("wrapper", "raw", "other", "other"), calls)
    }

    @Test
    fun `an empty batch registers nothing`() {
        registry.registerAll(owner) { }.close()

        assertTrue(registry.closeOwner(owner).isDone)
    }

    private inline fun <reified P : NmsPacket> listen(
        direction: PacketDirection = PacketDirection.SERVERBOUND,
        priority: SurfEventPriority = SurfEventPriority.NORMAL,
        ignoreCancelled: Boolean = true,
        owner: Any = this.owner,
        noinline handler: (PacketEvent<P>) -> Unit,
    ): PacketSubscription {
        return registry.register(
            owner = owner,
            direction = direction,
            packetType = P::class.java,
            priority = priority,
            ignoreCancelled = ignoreCancelled,
            handler = handler,
        )
    }

    private inline fun <reified P : Any> listenRaw(
        priority: SurfEventPriority = SurfEventPriority.NORMAL,
        noinline handler: (RawPacketEvent<P>) -> Unit,
    ): PacketSubscription {
        return registry.registerRaw(
            owner = owner,
            direction = PacketDirection.SERVERBOUND,
            packetType = P::class.java,
            priority = priority,
            ignoreCancelled = true,
            handler = handler,
        )
    }

    private fun serverbound(packet: Any, player: Player? = null): Any? {
        return registry.dispatch(
            direction = PacketDirection.SERVERBOUND,
            packet = packet,
            serverPlayer = null,
            player = player,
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

private const val NOT_WRAPPED = "not wrapped"

private open class RawBase

private class RawSign(var text: String = "original") : RawBase()

private class RawRename : RawBase()

@OptIn(NmsUseWithCaution::class)
private interface BaseWrapper : NmsPacket

@OptIn(NmsUseWithCaution::class)
private class SignWrapper(val raw: RawSign) : BaseWrapper {
    override val packetClass: Class<*> = SignWrapper::class.java
    var text: String
        get() = raw.text
        set(value) {
            raw.text = value
        }
}

@OptIn(NmsUseWithCaution::class)
private class RenameWrapper(val raw: RawRename) : BaseWrapper {
    override val packetClass: Class<*> = RenameWrapper::class.java
}

@OptIn(NmsUseWithCaution::class)
private class FakeWrapping : PacketWrapping {
    private val wraps = AtomicInteger()

    @Volatile
    var failsToResolveWrapperType = false

    val wrapCount: Int
        get() = wraps.get()

    override fun wrapperType(
        direction: PacketDirection,
        packetClass: Class<*>,
    ): Class<out NmsPacket>? {
        check(!failsToResolveWrapperType) { "Wrapper type lookup failed" }

        return when (packetClass) {
            RawSign::class.java -> SignWrapper::class.java
            RawRename::class.java -> RenameWrapper::class.java
            else -> null
        }
    }

    override fun wrap(direction: PacketDirection, packet: Any): NmsPacket? {
        wraps.incrementAndGet()

        return when (packet) {
            is RawSign -> if (packet.text == NOT_WRAPPED) null else SignWrapper(packet)
            is RawRename -> RenameWrapper(packet)
            else -> null
        }
    }

    override fun unwrap(wrapper: NmsPacket): Any {
        return when (wrapper) {
            is SignWrapper -> wrapper.raw
            is RenameWrapper -> wrapper.raw
            else -> error("Unknown wrapper $wrapper")
        }
    }

    override fun rawPacketDirection(packetClass: Class<*>): PacketDirection? {
        return PacketDirection.SERVERBOUND
    }
}
