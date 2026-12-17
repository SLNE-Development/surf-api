package dev.slne.surf.redis

import dev.slne.surf.redis.internal.FakeRedissonConnector
import dev.slne.surf.redis.internal.RedissonConnectionKey
import dev.slne.surf.redis.internal.SharedRedissonClientRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.modules.EmptySerializersModule
import org.redisson.config.Config
import org.redisson.misc.RedisURI
import kotlin.test.*

class OwnedRedisApiLifecycleTest {

    private val connector = FakeRedissonConnector()
    private val registry = SharedRedissonClientRegistry(connector)

    @Test
    fun `freezing twice fails with IllegalStateException`() {
        val api = newApi()
        api.freeze()

        assertFailsWith<IllegalStateException> { api.freeze() }
    }

    @Test
    fun `connecting before freezing fails with IllegalStateException`() {
        val api = newApi()

        assertFailsWith<IllegalStateException> { api.connect() }
        assertFalse(api.isConnected())
        assertTrue(connector.created.isEmpty())
    }

    @Test
    fun `connecting twice fails with IllegalStateException`() {
        val api = newApi().freezeAndConnect()

        assertFailsWith<IllegalStateException> { api.connect() }
        assertTrue(api.isConnected())
    }

    @Test
    fun `connecting after a disconnect fails with IllegalStateException`() {
        val api = newApi().freezeAndConnect()
        api.disconnect()

        assertFailsWith<IllegalStateException> { api.connect() }
        assertFalse(api.isConnected())
    }

    @Test
    fun `close disconnects the instance`() {
        val api = newApi().freezeAndConnect()

        api.close()

        assertFalse(api.isConnected())
        assertEquals(1, connector.totalShutdowns)
    }

    @Test
    fun `the redisson view fails before the connection opens`() {
        val api = newApi()

        assertFailsWith<IllegalStateException> { api.redisson.isShutdown }
        assertFailsWith<IllegalStateException> { api.redissonReactive.isShutdown }
    }

    @Test
    fun `the redisson view reaches the client while connected and fails after the disconnect`() {
        val api = newApi().freezeAndConnect()

        assertFalse(api.redisson.isShutdown)

        api.disconnect()

        assertFailsWith<IllegalStateException> { api.redisson.isShutdown }
    }

    @Test
    fun `the raw reactive client is only available while connected`() {
        val api = newApi()

        assertFailsWith<IllegalStateException> { api.rawRedissonReactive }

        api.freeze()
        api.connect()

        assertNotNull(api.rawRedissonReactive)

        api.disconnect()

        assertFailsWith<IllegalStateException> { api.rawRedissonReactive }
    }

    @Test
    fun `a disconnected instance is not alive`() = runBlocking {
        val api = newApi().freezeAndConnect()
        api.disconnect()

        assertFalse(api.isAlive())
    }

    @Test
    @Suppress("DEPRECATION")
    fun `the redisson views refuse to shut the shared client down`() {
        val api = newApi().freezeAndConnect()

        assertFailsWith<UnsupportedOperationException> { api.redisson.shutdown() }
        assertFailsWith<UnsupportedOperationException> { api.redissonReactive.shutdown() }
        assertEquals(0, connector.totalShutdowns)
    }

    private fun newApi(): OwnedRedisApi {
        val address = "redis://127.0.0.1:6379"
        val config = Config()
        config.useSingleServer().setAddress(address)

        return OwnedRedisApi(
            config = config,
            connectionKey = RedissonConnectionKey.of(RedisURI(address)),
            pluginName = "demo",
            json = RedisApi.createJson(EmptySerializersModule()),
            registry = registry,
        )
    }
}
