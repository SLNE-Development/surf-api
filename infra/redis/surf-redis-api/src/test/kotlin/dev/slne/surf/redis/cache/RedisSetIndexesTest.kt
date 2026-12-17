package dev.slne.surf.redis.cache

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RedisSetIndexesTest {

    private class Names : RedisSetIndexes<String>() {
        val length by indexOne(valueOf = { name -> name.length })
        val initial by indexOne(
            name = "first-letter",
            valueOf = { name -> name.firstOrNull() },
        )
    }

    @Test
    fun `an index is named after its property unless a name is given`() {
        assertEquals(setOf("length", "first-letter"), Names().names)
    }

    @Test
    fun `an index name with a colon is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            object : RedisSetIndexes<String>() {
                val broken by indexOne(name = "by:length", valueOf = { name -> name.length })
            }
        }
    }
}
