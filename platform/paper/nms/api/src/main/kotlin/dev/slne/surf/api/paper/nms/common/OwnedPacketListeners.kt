package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.event.SurfEventPriority
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.PacketSubscription
import dev.slne.surf.api.paper.nms.listener.SurfPaperPacketListeners
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.NmsClientboundPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.NmsServerboundPacket
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.reflect.KClass
import kotlin.time.Duration

/**
 * The packet handlers of one owner, a plugin or surf-api itself, in a [PacketHandlerRegistry].
 *
 * Lambda handlers and the `@PacketHandler` beans passed to [registerBeans] belong to one owner
 * object that this class creates, so they live exactly as long as this instance. [closeAndDrain]
 * ends them: it refuses further registrations, removes every handler and waits for the handlers
 * that are running. The owner is not reused; an instance lives for one owner lifetime and is
 * closed once.
 *
 * Whether the owner may register raw handlers is decided by the [PacketHandlerDiscovery] it is
 * given: one without a raw packet direction rejects them.
 *
 * @param name names the owner in the registry's log messages
 */
@InternalSurfApi
@OptIn(NmsUseWithCaution::class)
class OwnedPacketListeners(
    name: String,
    private val registry: PacketHandlerRegistry,
    private val discovery: PacketHandlerDiscovery,
) : SurfPaperPacketListeners {
    private val owner = Owner(name)
    private val lock = ReentrantLock()
    private var closing: CompletableFuture<Unit>? = null

    override fun <P : NmsServerboundPacket> onServerbound(
        packetType: KClass<P>,
        priority: SurfEventPriority,
        ignoreCancelled: Boolean,
        handler: (PacketEvent<P>) -> Unit,
    ): PacketSubscription {
        return register(
            direction = PacketDirection.SERVERBOUND,
            packetType = packetType,
            priority = priority,
            ignoreCancelled = ignoreCancelled,
            handler = handler,
        )
    }

    override fun <P : NmsClientboundPacket> onClientbound(
        packetType: KClass<P>,
        priority: SurfEventPriority,
        ignoreCancelled: Boolean,
        handler: (PacketEvent<P>) -> Unit,
    ): PacketSubscription {
        return register(
            direction = PacketDirection.CLIENTBOUND,
            packetType = packetType,
            priority = priority,
            ignoreCancelled = ignoreCancelled,
            handler = handler,
        )
    }

    /**
     * Registers the `@PacketHandler` methods of every bean of [beans], one bean after the other.
     *
     * A bean with an invalid handler fails the call; the beans before it stay registered until
     * [closeAndDrain].
     *
     * @throws IllegalStateException if this owner is closed
     * @throws IllegalArgumentException if a bean declares no handler method or an invalid one
     */
    fun registerBeans(beans: Collection<Any>) {
        lock.withLock {
            checkOpen()

            for (bean in beans) {
                discovery.register(owner, bean)
            }
        }
    }

    /**
     * Closes this owner: refuses further registrations, removes its handlers and waits until no
     * handler of it is running.
     *
     * Call it from the thread that runs the lifecycle, never from a packet handler or a Netty event
     * loop thread, which would wait for itself. A later call removes nothing and waits again for
     * the handlers that the first call found running.
     *
     * @param timeout how long to wait for running handlers
     * @return `true` if every handler returned in time
     */
    fun closeAndDrain(timeout: Duration): Boolean {
        val drained = lock.withLock {
            closing ?: registry.closeOwner(owner).also { closing = it }
        }

        try {
            drained.get(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            return false
        }

        return true
    }

    private fun <P : NmsPacket> register(
        direction: PacketDirection,
        packetType: KClass<P>,
        priority: SurfEventPriority,
        ignoreCancelled: Boolean,
        handler: (PacketEvent<P>) -> Unit,
    ): PacketSubscription {
        lock.withLock {
            checkOpen()

            return registry.register(
                owner = owner,
                direction = direction,
                packetType = packetType.java,
                priority = priority,
                ignoreCancelled = ignoreCancelled,
                handler = handler,
            )
        }
    }

    private fun checkOpen() {
        check(closing == null) { "The packet handlers of $owner are closed" }
    }

    private class Owner(private val name: String) {
        override fun toString(): String = name
    }
}
