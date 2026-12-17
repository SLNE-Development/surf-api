package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.event.SurfEventPriority
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.PacketSubscription
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import org.bukkit.entity.Player
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Holds the packet handlers of every owner and dispatches packets to them.
 *
 * Handlers are ordered by priority, then by registration, across raw and wrapper handlers. A
 * handler for a type receives every subtype of it. Cancellation works as on the event bus: no
 * handler ends the dispatch, [SurfEventPriority.MONITOR] handlers see the final state and must not
 * change the packet; a cancellation or raw replacement they make is ignored. A serverbound handler
 * that throws drops the packet and ends the dispatch, a clientbound one is logged and the dispatch
 * continues. A failure to wrap or to resolve the wrapper type of a packet is logged: it drops a
 * serverbound packet and passes a clientbound one on.
 *
 * Registration is serialized by one lock and publishes an immutable snapshot, so [dispatch] takes
 * no lock and sees either the state before or after a change. Each snapshot starts with an empty
 * cache of the handlers per packet class.
 *
 * Every handler belongs to an owner. [closeOwner] stops further invocations of the owner's handlers
 * and removes them. It never blocks; the returned future completes when the invocations in flight
 * have returned.
 *
 * @param wrapping maps raw packets to wrappers
 */
@InternalSurfApi
@OptIn(NmsUseWithCaution::class)
class PacketHandlerRegistry(private val wrapping: PacketWrapping) {
    private companion object {
        val log = logger()

        val ENTRY_ORDER: Comparator<Entry> = Comparator.comparingInt<Entry> { it.priority.ordinal }
            .thenComparingLong { it.sequence }
    }

    private val lock = ReentrantLock()
    private val owners = HashMap<Any, OwnerAdmission>()
    private var nextSequence = 0L
    private val reportedResolutions = ConcurrentHashMap.newKeySet<Class<*>>()

    @Volatile
    private var state = State(emptyList())

    /**
     * Registers [handler] for packets whose wrapper is a [packetType].
     *
     * Packets without a wrapper never reach it.
     */
    fun <P : NmsPacket> register(
        owner: Any,
        direction: PacketDirection,
        packetType: Class<P>,
        priority: SurfEventPriority,
        ignoreCancelled: Boolean,
        handler: (PacketEvent<P>) -> Unit,
    ): PacketSubscription {
        return registerAll(owner) {
            add(
                direction = direction,
                packetType = packetType,
                priority = priority,
                ignoreCancelled = ignoreCancelled,
                handler = handler,
            )
        }
    }

    /**
     * Registers [handler] for raw packets that are a [packetType].
     */
    fun <P : Any> registerRaw(
        owner: Any,
        direction: PacketDirection,
        packetType: Class<P>,
        priority: SurfEventPriority,
        ignoreCancelled: Boolean,
        handler: (RawPacketEvent<P>) -> Unit,
    ): PacketSubscription {
        return registerAll(owner) {
            addRaw(
                direction = direction,
                packetType = packetType,
                priority = priority,
                ignoreCancelled = ignoreCancelled,
                handler = handler,
            )
        }
    }

    /**
     * Registers every handler that [build] adds for [owner], in a single published state.
     *
     * A dispatch sees all of them or none. The returned subscription removes all of them; it is
     * idempotent.
     */
    fun registerAll(owner: Any, build: Batch.() -> Unit): PacketSubscription {
        val batch = Batch()
        batch.build()

        return add(owner, batch.handlers)
    }

    /**
     * Removes every handler of [owner] and refuses further invocations of them.
     *
     * A later registration for [owner] is admitted again; the close does not fence the owner.
     *
     * @return a future that completes once no handler of [owner] is running. When a handler is in
     *   flight, it completes on the thread of the last handler to return, which may be a Netty
     *   event loop thread; chained actions run there.
     */
    fun closeOwner(owner: Any): CompletableFuture<Unit> {
        lock.withLock {
            val admission = owners.remove(owner) ?: return CompletableFuture.completedFuture(Unit)
            val drained = admission.close()

            publish(state.entries.filterNot { it.admission === admission })

            return drained
        }
    }

    /**
     * Runs the handlers of [direction] on [packet].
     *
     * @param serverPlayer the `ServerPlayer` of the connection, `null` before it has one
     * @param player the Bukkit player of the connection, `null` before it has one
     * @return the packet to pass on, which is [packet] unless a handler replaced it, or `null` if
     *   the packet is dropped
     */
    fun dispatch(
        direction: PacketDirection,
        packet: Any,
        serverPlayer: Any?,
        player: Player?,
    ): Any? {
        val entries = try {
            state.candidates(direction, packet.javaClass)
        } catch (outOfMemoryError: OutOfMemoryError) {
            throw outOfMemoryError
        } catch (t: Throwable) {
            reportResolution(direction, packet.javaClass, t)

            return packet.takeIf { direction == PacketDirection.CLIENTBOUND }
        }

        if (entries.isEmpty()) return packet

        val event = PacketDispatch(wrapping, direction, packet, serverPlayer, player)

        for (entry in entries) {
            if (!entry.shouldRun(event.isCancelled) || !entry.admission.enter()) continue

            try {
                if (entry.priority == SurfEventPriority.MONITOR) {
                    event.observe { entry.invoker(event) }
                } else {
                    entry.invoker(event)
                }
            } catch (outOfMemoryError: OutOfMemoryError) {
                throw outOfMemoryError
            } catch (t: Throwable) {
                report(entry, packet.javaClass, t)

                if (direction == PacketDirection.SERVERBOUND) return null
            } finally {
                entry.admission.exit()
            }
        }

        if (event.isCancelled) return null

        return commit(event, direction)
    }

    private fun commit(event: PacketDispatch, direction: PacketDirection): Any? {
        val uncommitted = event.raw

        try {
            event.commit()
        } catch (outOfMemoryError: OutOfMemoryError) {
            throw outOfMemoryError
        } catch (t: Throwable) {
            log.atSevere()
                .withCause(t)
                .log("Failed to unwrap %s packet %s", direction, uncommitted.javaClass.name)

            return uncommitted.takeIf { direction == PacketDirection.CLIENTBOUND }
        }

        return event.raw
    }

    private fun report(entry: Entry, packetClass: Class<*>, cause: Throwable) {
        if (!entry.reportedPacketClasses.add(packetClass)) return

        val consequence = if (entry.direction == PacketDirection.SERVERBOUND) {
            "the packet is dropped"
        } else {
            "the dispatch continues"
        }

        log.atSevere()
            .withCause(cause)
            .log(
                "Packet handler of %s for %s failed on %s, %s",
                entry.owner,
                entry.packetType.name,
                packetClass.name,
                consequence,
            )
    }

    private fun reportResolution(
        direction: PacketDirection,
        packetClass: Class<*>,
        cause: Throwable,
    ) {
        if (!reportedResolutions.add(packetClass)) return

        val consequence = if (direction == PacketDirection.SERVERBOUND) {
            "the packet is dropped"
        } else {
            "the packet is passed on"
        }

        log.atSevere()
            .withCause(cause)
            .log(
                "Failed to resolve the handlers of %s packet %s, %s",
                direction,
                packetClass.name,
                consequence,
            )
    }

    private fun add(owner: Any, handlers: List<Handler>): PacketSubscription {
        if (handlers.isEmpty()) return Subscription(emptyList())

        lock.withLock {
            val admission = owners.getOrPut(owner) { OwnerAdmission() }
            val added = handlers.map { handler ->
                Entry(
                    owner = owner,
                    direction = handler.direction,
                    packetType = handler.packetType,
                    isRaw = handler.isRaw,
                    priority = handler.priority,
                    ignoreCancelled = handler.ignoreCancelled,
                    sequence = nextSequence++,
                    admission = admission,
                    invoker = handler.invoker,
                )
            }

            publish(state.entries + added)

            return Subscription(added)
        }
    }

    private fun remove(removed: List<Entry>) {
        lock.withLock {
            val remaining = state.entries.filterNot { it in removed }

            if (remaining.size != state.entries.size) {
                publish(remaining)
            }
        }
    }

    private fun publish(entries: List<Entry>) {
        state = State(entries.sortedWith(ENTRY_ORDER))
    }

    private inner class State(val entries: List<Entry>) {
        private val caches = Array(PacketDirection.entries.size) {
            ConcurrentHashMap<Class<*>, Array<Entry>>()
        }

        fun candidates(direction: PacketDirection, packetClass: Class<*>): Array<Entry> {
            return caches[direction.ordinal].computeIfAbsent(packetClass) {
                val wrapperType = wrapping.wrapperType(direction, packetClass)

                entries
                    .filter { it.accepts(direction, packetClass, wrapperType) }
                    .toTypedArray()
            }
        }
    }

    private class Entry(
        val owner: Any,
        val direction: PacketDirection,
        val packetType: Class<*>,
        val isRaw: Boolean,
        val priority: SurfEventPriority,
        val ignoreCancelled: Boolean,
        val sequence: Long,
        val admission: OwnerAdmission,
        val invoker: (PacketDispatch) -> Unit,
    ) {
        @Suppress("HasPlatformType")
        val reportedPacketClasses = ConcurrentHashMap.newKeySet<Class<*>>()

        fun accepts(
            direction: PacketDirection,
            packetClass: Class<*>,
            wrapperType: Class<out NmsPacket>?,
        ): Boolean {
            if (direction != this.direction) return false

            if (isRaw) return packetType.isAssignableFrom(packetClass)

            return wrapperType != null && packetType.isAssignableFrom(wrapperType)
        }

        fun shouldRun(isCancelled: Boolean): Boolean {
            return !isCancelled || !ignoreCancelled || priority == SurfEventPriority.MONITOR
        }
    }

    private class OwnerAdmission {
        private val inFlight = AtomicInteger()

        @Volatile
        private var isClosed = false

        private val drained = CompletableFuture<Unit>()

        fun enter(): Boolean {
            inFlight.incrementAndGet()

            if (!isClosed) return true

            exit()

            return false
        }

        fun exit() {
            if (inFlight.decrementAndGet() == 0 && isClosed) {
                drained.complete(Unit)
            }
        }

        fun close(): CompletableFuture<Unit> {
            isClosed = true

            if (inFlight.get() == 0) {
                drained.complete(Unit)
            }

            return drained
        }
    }

    private inner class Subscription(private val entries: List<Entry>) : PacketSubscription {
        override fun close() {
            remove(entries)
        }
    }

    /**
     * The handlers that one [registerAll] call adds.
     */
    @InternalSurfApi
    class Batch internal constructor() {
        internal val handlers = ArrayList<Handler>()

        /**
         * Adds [handler] for packets whose wrapper is a [packetType].
         *
         * Packets without a wrapper never reach it.
         */
        fun <P : NmsPacket> add(
            direction: PacketDirection,
            packetType: Class<P>,
            priority: SurfEventPriority,
            ignoreCancelled: Boolean,
            handler: (PacketEvent<P>) -> Unit,
        ) {
            handlers += Handler(
                direction = direction,
                packetType = packetType,
                isRaw = false,
                priority = priority,
                ignoreCancelled = ignoreCancelled,
                invoker = { event ->
                    if (event.resolveWrapper() != null) {
                        @Suppress("UNCHECKED_CAST")
                        handler(event as PacketEvent<P>)
                    }
                },
            )
        }

        /**
         * Adds [handler] for raw packets that are a [packetType].
         */
        fun <P : Any> addRaw(
            direction: PacketDirection,
            packetType: Class<P>,
            priority: SurfEventPriority,
            ignoreCancelled: Boolean,
            handler: (RawPacketEvent<P>) -> Unit,
        ) {
            handlers += Handler(
                direction = direction,
                packetType = packetType,
                isRaw = true,
                priority = priority,
                ignoreCancelled = ignoreCancelled,
                invoker = { event ->
                    event.commit()

                    @Suppress("UNCHECKED_CAST")
                    handler(event.rawEvent as RawPacketEvent<P>)
                },
            )
        }
    }

    internal class Handler(
        val direction: PacketDirection,
        val packetType: Class<*>,
        val isRaw: Boolean,
        val priority: SurfEventPriority,
        val ignoreCancelled: Boolean,
        val invoker: (PacketDispatch) -> Unit,
    )
}
