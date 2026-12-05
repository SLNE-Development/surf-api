package dev.slne.surf.api.paper.scenario.test

import org.geysermc.mcprotocollib.network.packet.Packet

/**
 * The latest packets a bot recorded, addressed by their position in the whole stream.
 *
 * Nothing is kept until [start] ran, so scenarios that never read packets do not pay for them. At
 * most [capacity] packets are kept: a position whose packet was dropped reads as the oldest kept
 * one. Safe to use from MCProtocolLib's threads and the test thread.
 */
internal class PacketRecording(private val capacity: Int = DEFAULT_CAPACITY) {

    private val packets = ArrayDeque<Packet>()

    private var isActive = false

    private var dropped = 0

    /**
     * Starts keeping packets; a second call changes nothing.
     */
    @Synchronized
    fun start() {
        isActive = true
    }

    @Synchronized
    fun add(packet: Packet) {
        if (!isActive) return

        if (packets.size == capacity) {
            packets.removeFirst()
            dropped++
        }

        packets.addLast(packet)
    }

    /**
     * The position after the latest packet, which the next packet takes.
     */
    @Synchronized
    fun mark(): Int {
        return dropped + packets.size
    }

    /**
     * The kept packets at or after position [from].
     */
    @Synchronized
    fun since(from: Int): List<Packet> {
        return packets.drop((from - dropped).coerceAtLeast(0))
    }

    private companion object {
        const val DEFAULT_CAPACITY = 5_000
    }
}
