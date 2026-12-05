package dev.slne.surf.api.paper.scenario.test

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.cloudburstmc.math.vector.Vector3i
import org.geysermc.mcprotocollib.network.packet.Packet
import org.geysermc.mcprotocollib.protocol.data.game.entity.`object`.Direction
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.PlayerAction
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundPlayerActionPacket
import org.opentest4j.AssertionFailedError
import java.util.concurrent.atomic.AtomicInteger

private val actionSequence = AtomicInteger()

/**
 * The text of this component without formatting, or an empty string for `null`.
 */
internal fun Component?.plain(): String {
    return if (this == null) "" else PlainTextComponentSerializer.plainText().serialize(this)
}

/**
 * The recorded packets of type [P] at or after position [from] of the recording.
 */
internal inline fun <reified P : Packet> Bot.packets(from: Int = 0): List<P> {
    return packets(P::class.java, from)
}

/**
 * Waits until a recorded packet of type [P] at or after position [from] matches [predicate].
 *
 * A failure lists the recorded packets since [from], because the packet a wait expected is
 * usually there in a shape the test did not anticipate.
 */
internal inline fun <reified P : Packet> Bot.awaitPacket(
    description: String,
    from: Int = 0,
    noinline predicate: (P) -> Boolean = { true },
): P {
    try {
        return awaitPacket(P::class.java, description, from, predicate)
    } catch (failure: AssertionFailedError) {
        val recorded = packets(Packet::class.java, from).takeLast(RECORDED_EXCERPT)
        val excerpt = recorded.joinToString("\n") { packet ->
            "  | ${packet.toString().take(PACKET_EXCERPT)}"
        }

        throw AssertionFailedError(
            "${failure.message}\nThe last ${recorded.size} recorded packets since the wait " +
                "began:\n$excerpt",
            failure,
        )
    }
}

/**
 * Starts breaking the block at [position] from above, which destroys it at once in creative mode.
 */
internal fun Bot.startBreaking(position: BlockPosition) {
    send(
        ServerboundPlayerActionPacket(
            PlayerAction.START_DIGGING,
            Vector3i.from(position.x, position.y, position.z),
            Direction.UP,
            actionSequence.incrementAndGet(),
        ),
    )
}

internal const val RECORDED_EXCERPT = 25

internal const val PACKET_EXCERPT = 300
