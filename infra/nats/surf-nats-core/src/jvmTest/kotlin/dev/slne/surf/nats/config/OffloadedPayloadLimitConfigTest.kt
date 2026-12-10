package dev.slne.surf.nats.config

import dev.slne.surf.api.config.type.number.IntOr
import dev.slne.surf.nats.protocol.ProtocolDefaults
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OffloadedPayloadLimitConfigTest {

    @Test
    fun `limit defaults to the protocol default`() {
        assertEquals(
            ProtocolDefaults.MAX_OFFLOADED_PAYLOAD_BYTES,
            NatsConfig().maxOffloadedPayload,
        )
        assertEquals(33_554_432, NatsConfig().maxOffloadedPayload)
    }

    @Test
    fun `configured limit replaces the default`() {
        val config = NatsConfig(maxOffloadedPayloadBytes = IntOr.Default(1_000_000))

        assertEquals(1_000_000, config.maxOffloadedPayload)
    }

    @Test
    fun `limit that is not positive fails validation`() {
        for (limit in listOf(0, -1)) {
            val config = NatsConfig(maxOffloadedPayloadBytes = IntOr.Default(limit))

            assertFailsWith<IllegalStateException> { config.validate() }
        }
    }
}
