package dev.slne.surf.api.redis

import dev.slne.redisfixture.cache.CacheConsumer
import dev.slne.redisfixture.cache.Clan
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.standalone.StandaloneApplication
import dev.slne.surf.api.standalone.SurfApiStandaloneBootstrap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.getBean
import org.testcontainers.junit.jupiter.Testcontainers
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds

/**
 * Checks the namespace handling and the negative caching of the simple Redis caches against a
 * real Redis.
 */
@Testcontainers(disabledWithoutDocker = true)
class SimpleCacheNegativeTtlTest {

    @TempDir
    lateinit var dataDirectory: Path

    private lateinit var caches: CacheConsumer

    @BeforeEach
    fun startApplication() = runTest {
        SharedRedisContainer.writeConfig(dataDirectory)

        SurfApiStandaloneBootstrap.bootstrap(
            StandaloneApplication(
                name = "simple-cache-negative-ttl",
                basePackages = listOf("dev.slne.redisfixture.cache"),
                classLoader = CacheConsumer::class.java.classLoader,
                dataDirectory = dataDirectory,
            ),
        )
        SurfApiStandaloneBootstrap.enable(registerShutdownHook = false)

        caches = SurfContexts.root.getBean<CacheConsumer>()
    }

    @AfterEach
    fun shutDown() = runTest {
        SurfApiStandaloneBootstrap.shutdown()
    }

    @Test
    fun `namespaces that differ only by a colon do not collide`() = runTest {
        caches.colonNamespace.put("alpha", "from-colon")

        assertNull(caches.underscoreNamespace.getCached("alpha"))

        caches.underscoreNamespace.put("alpha", "from-underscore")

        assertEquals("from-colon", caches.colonNamespace.getCached("alpha"))
        assertEquals("from-underscore", caches.underscoreNamespace.getCached("alpha"))
    }

    @Test
    fun `a null loader result is cached for the negative ttl`() = runTest {
        val loads = AtomicInteger()
        val loader: suspend () -> String? = {
            loads.incrementAndGet()
            null
        }

        assertNull(caches.expiringNegatives.cachedOrLoadNullable("missing", loader = loader))
        assertNull(caches.expiringNegatives.cachedOrLoadNullable("missing", loader = loader))
        assertEquals(1, loads.get())

        withContext(Dispatchers.Default) { delay(1500.milliseconds) }

        assertNull(caches.expiringNegatives.cachedOrLoadNullable("missing", loader = loader))
        assertEquals(2, loads.get())
    }

    @Test
    fun `a null loader result is loaded again without a negative ttl`() = runTest {
        val loads = AtomicInteger()
        val loader: suspend () -> String? = {
            loads.incrementAndGet()
            null
        }

        assertNull(caches.noNegatives.cachedOrLoadNullable("missing", loader = loader))
        assertNull(caches.noNegatives.cachedOrLoadNullable("missing", loader = loader))

        assertEquals(2, loads.get())
    }

    @Test
    fun `a null index result is cached for its index value only`() = runTest {
        val loads = AtomicInteger()
        val loader: suspend () -> Clan? = {
            loads.incrementAndGet()
            null
        }

        val owner = caches.indexes.byOwner

        assertNull(caches.clans.findCachedByIndexOrLoadNullable(owner, "ann", loader = loader))
        assertNull(caches.clans.findCachedByIndexOrLoadNullable(owner, "ann", loader = loader))
        assertEquals(1, loads.get())

        assertNull(caches.clans.findCachedByIndexOrLoadNullable(owner, "bob", loader = loader))
        assertEquals(2, loads.get())
    }

    @Test
    fun `putting an element ends the cached null of its index value`() = runTest {
        val clan = Clan(id = "c1", owner = "cy")

        val owner = caches.indexes.byOwner

        assertNull(caches.clans.findCachedByIndexOrLoadNullable(owner, "cy") { null })

        caches.clans.put(clan)

        val found = caches.clans.findCachedByIndexOrLoadNullable(owner, "cy") {
            error("the loader must not run for a cached element")
        }

        assertEquals(clan, found)
    }

    @Test
    fun `an element put while the loader runs is not hidden by its null result`() = runTest {
        val clan = Clan(id = "c2", owner = "eve")

        val owner = caches.indexes.byOwner

        val racing = caches.clans.findCachedByIndexOrLoadNullable(owner, "eve") {
            caches.clans.put(clan)
            null
        }

        assertNull(racing)

        val found = caches.clans.findCachedByIndexOrLoadNullable(owner, "eve") {
            error("the loader must not run for a cached element")
        }

        assertEquals(clan, found)
    }

    @Test
    fun `a null index result is loaded again without a negative ttl`() = runTest {
        val loads = AtomicInteger()
        val loader: suspend () -> Clan? = {
            loads.incrementAndGet()
            null
        }

        val owner = caches.indexes.byOwner

        val noNegativeClans = caches.noNegativeClans

        assertNull(noNegativeClans.findCachedByIndexOrLoadNullable(owner, "dee", loader = loader))
        assertNull(noNegativeClans.findCachedByIndexOrLoadNullable(owner, "dee", loader = loader))

        assertEquals(2, loads.get())
    }
}
