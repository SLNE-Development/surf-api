package dev.slne.surf.redis

import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.stream.IntStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RedisComponentProviderImplTest {

    @Test
    fun `an origin id is built from the client id and never repeats`() {
        val provider = RedisComponentProviderImpl()
        val originIds = ConcurrentHashMap.newKeySet<String>()

        IntStream.range(0, ORIGIN_COUNT)
            .parallel()
            .forEach { originIds.add(provider.createOriginId()) }

        assertEquals(ORIGIN_COUNT, originIds.size)

        for (originId in originIds) {
            assertTrue(originId.startsWith("${provider.clientId}-"), originId)
            assertFalse(originId.contains('\u0000'), originId)
        }
    }

    private companion object {
        const val ORIGIN_COUNT = 1_000
    }
}
