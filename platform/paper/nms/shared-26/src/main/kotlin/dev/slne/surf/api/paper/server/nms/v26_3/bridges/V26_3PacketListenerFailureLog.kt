package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import com.github.benmanes.caffeine.cache.Caffeine
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.paper.nms.common.NmsComponent
import java.util.concurrent.ConcurrentHashMap

/**
 * Logs a throwing serverbound packet listener once per listener and packet type.
 *
 * A client chooses how many packets it sends, so a listener that fails on every packet of a type
 * would otherwise write one stack trace per packet. [forget] drops the record of a listener that
 * is unregistered.
 *
 * Listeners are held weakly and compared by identity. A [report] that runs after [forget], for
 * example on a Netty thread while the listener is being unregistered, therefore does not keep the
 * listener and its plugin class loader reachable.
 */
@Suppress("ClassName")
@NmsComponent
open class V26_3PacketListenerFailureLog {
    private val log = logger()

    private val reportedPacketClasses = Caffeine.newBuilder()
        .weakKeys()
        .build<Any, MutableSet<Class<*>>>()

    fun report(listener: Any, packetClass: Class<*>, cause: Throwable) {
        val packetClasses = reportedPacketClasses.get(listener) { ConcurrentHashMap.newKeySet() }

        if (packetClasses.add(packetClass)) {
            write(listener, packetClass, cause)
        }
    }

    fun forget(listener: Any) {
        reportedPacketClasses.invalidate(listener)
    }

    protected open fun write(listener: Any, packetClass: Class<*>, cause: Throwable) {
        log.atSevere()
            .withCause(cause)
            .log(
                "Serverbound packet listener $listener failed on ${packetClass.name}; the packet " +
                    "is cancelled. Further failures of this listener on this packet type are " +
                    "not logged.",
            )
    }
}
