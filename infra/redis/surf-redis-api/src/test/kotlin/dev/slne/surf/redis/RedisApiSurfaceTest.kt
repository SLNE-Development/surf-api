package dev.slne.surf.redis

import dev.slne.surf.redis.cache.SimpleRedisCache
import dev.slne.surf.redis.cache.SimpleSetRedisCache
import dev.slne.surf.redis.sync.SyncStructure
import reactor.core.Disposable
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RedisApiSurfaceTest {

    private val lifecycleMembers = setOf(
        "freeze",
        "connect",
        "freezeAndConnect",
        "disconnect",
        "close",
    )

    @Test
    fun `the consumer view has no lifecycle members and no OS type`() {
        val publicMethods = RedisApi::class.java.methods.map { it.name }.toSet()

        assertEquals(emptySet(), publicMethods intersect lifecycleMembers)
        assertFalse("getRedisOsType" in publicMethods)
    }

    @Test
    fun `the consumer view cannot be instantiated or extended by a consumer`() {
        assertTrue(Modifier.isAbstract(RedisApi::class.java.modifiers))
        assertTrue(RedisApi::class.java.constructors.all { it.isSynthetic })
    }

    @Test
    fun `the owned view adds the lifecycle and is closeable`() {
        val publicMethods = OwnedRedisApi::class.java.declaredMethods
            .filter { Modifier.isPublic(it.modifiers) }
            .map { it.name }
            .toSet()

        assertTrue(RedisApi::class.java.isAssignableFrom(OwnedRedisApi::class.java))
        assertTrue(AutoCloseable::class.java.isAssignableFrom(OwnedRedisApi::class.java))
        assertTrue(publicMethods.containsAll(lifecycleMembers))
    }

    @Test
    fun `the managed view is no owned view`() {
        assertFalse(OwnedRedisApi::class.java.isAssignableFrom(ManagedRedisApi::class.java))
        assertFalse(ManagedRedisApi::class.java.isAssignableFrom(OwnedRedisApi::class.java))
    }

    @Test
    fun `caches and structures are no Disposable`() {
        val types = listOf(
            SyncStructure::class.java,
            SimpleRedisCache::class.java,
            SimpleSetRedisCache::class.java,
        )

        for (type in types) {
            assertFalse(Disposable::class.java.isAssignableFrom(type), type.name)
        }
    }
}
