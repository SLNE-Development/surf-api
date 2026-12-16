package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import org.bukkit.entity.Player

/**
 * The state of one packet during a dispatch, shown to wrapper handlers as a [PacketEvent] and to
 * raw handlers as a [rawEvent].
 *
 * The wrapper is created on first use and written back to [raw] by [commit]. Replacing the raw
 * packet discards the wrapper. Only the dispatching thread touches an instance.
 */
@OptIn(NmsUseWithCaution::class)
internal class PacketDispatch(
    private val wrapping: PacketWrapping,
    private val direction: PacketDirection,
    raw: Any,
    serverPlayer: Any?,
    override val player: Player?,
) : PacketEvent<NmsPacket> {
    var raw: Any = raw
        private set

    private var wrapper: NmsPacket? = null
    private var isWrapperResolved = false

    override var isCancelled: Boolean = false

    override val packet: NmsPacket
        get() = checkNotNull(wrapper) { "The packet is not wrapped" }

    val rawEvent: RawPacketEvent<Any> = RawEvent(serverPlayer)

    fun resolveWrapper(): NmsPacket? {
        if (!isWrapperResolved) {
            isWrapperResolved = true
            wrapper = wrapping.wrap(direction, raw)
        }

        return wrapper
    }

    fun commit() {
        val wrapper = wrapper ?: return

        raw = wrapping.unwrap(wrapper)
    }

    fun observe(block: () -> Unit) {
        val wasCancelled = isCancelled
        val observedRaw = raw
        val observedWrapper = wrapper
        val wasWrapperResolved = isWrapperResolved

        try {
            block()
        } finally {
            isCancelled = wasCancelled
            raw = observedRaw
            wrapper = observedWrapper
            isWrapperResolved = wasWrapperResolved
        }
    }

    private fun replaceRaw(replacement: Any) {
        if (replacement === raw) return

        raw = replacement
        wrapper = null
        isWrapperResolved = false
    }

    private inner class RawEvent(override val serverPlayer: Any?) : RawPacketEvent<Any> {
        override var packet: Any
            get() = raw
            set(value) {
                require(value.javaClass == raw.javaClass) {
                    "A replacement must be a ${raw.javaClass.name}, not a ${value.javaClass.name}"
                }

                replaceRaw(value)
            }

        override var isCancelled: Boolean
            get() = this@PacketDispatch.isCancelled
            set(value) {
                this@PacketDispatch.isCancelled = value
            }
    }
}
