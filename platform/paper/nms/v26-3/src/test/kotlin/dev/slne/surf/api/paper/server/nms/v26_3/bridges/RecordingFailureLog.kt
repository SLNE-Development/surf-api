package dev.slne.surf.api.paper.server.nms.v26_3.bridges

/**
 * A [V26_3PacketListenerFailureLog] that records the failures it would write.
 */
class RecordingFailureLog : V26_3PacketListenerFailureLog() {

    val writes = mutableListOf<Write>()

    override fun write(listener: Any, packetClass: Class<*>, cause: Throwable) {
        writes.add(Write(listener, packetClass, cause))
    }

    data class Write(val listener: Any, val packetClass: Class<*>, val cause: Throwable)
}
