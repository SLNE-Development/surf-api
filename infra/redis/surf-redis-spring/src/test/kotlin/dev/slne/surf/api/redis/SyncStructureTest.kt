package dev.slne.surf.api.redis

import dev.slne.redisfixture.consumer.RedisConsumer
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.standalone.StandaloneApplication
import dev.slne.surf.api.standalone.SurfApiStandaloneBootstrap
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.RedisComponentProvider
import dev.slne.surf.redis.codec.default.StringBinaryCodec
import dev.slne.surf.redis.sync.SyncStructure
import dev.slne.surf.redis.sync.list.SyncList
import dev.slne.surf.redis.sync.map.SyncMap
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.util.ManagedRedisComponent
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.getBean
import org.testcontainers.junit.jupiter.Testcontainers
import java.nio.file.Path
import java.util.concurrent.BlockingQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * A change that reached a listener, and the thread that delivered it.
 */
class Delivery<out L>(val change: L, val thread: Thread)

typealias Deliveries<L> = BlockingQueue<Delivery<L>>

/**
 * Base of the tests that run several nodes of sync structures against one Redis.
 *
 * A node is a [RedisApi] view on the connection of the standalone application. A structure ignores
 * the stream events it wrote itself and applies those of every other structure, so two nodes in
 * one JVM behave as two JVMs would.
 */
@Testcontainers(disabledWithoutDocker = true)
abstract class SyncStructureTest {

    @TempDir
    lateinit var dataDirectory: Path

    private lateinit var redis: RedisApi
    private val structures = ArrayList<ManagedRedisComponent>()

    @BeforeEach
    fun startApplication() = runTest {
        SharedRedisContainer.writeConfig(dataDirectory)

        SurfApiStandaloneBootstrap.bootstrap(
            StandaloneApplication(
                name = "sync-structure",
                basePackages = listOf("dev.slne.redisfixture.consumer"),
                classLoader = RedisConsumer::class.java.classLoader,
                dataDirectory = dataDirectory,
            ),
        )
        SurfApiStandaloneBootstrap.enable(registerShutdownHook = false)

        redis = SurfContexts.root.getBean<RedisApi>()
    }

    @AfterEach
    fun shutDown() = runTest {
        for (structure in structures) {
            structure.dispose()
        }

        SurfApiStandaloneBootstrap.shutdown()
    }

    protected fun node(name: String): RedisApi {
        val view = mockk<RedisApi>(name)
        every { view.rawRedisson } returns redis.rawRedisson
        every { view.rawRedissonReactive } returns redis.rawRedissonReactive

        return view
    }

    protected fun syncList(id: String, node: RedisApi): SyncList<String> {
        return started(
            RedisComponentProvider.instance.createSyncList(
                id,
                StringBinaryCodec,
                SyncList.DEFAULT_TTL,
                node,
            ),
        )
    }

    protected fun syncSet(id: String, node: RedisApi): SyncSet<String> {
        return started(
            RedisComponentProvider.instance.createSyncSet(
                id,
                StringBinaryCodec,
                SyncSet.DEFAULT_TTL,
                node,
            ),
        )
    }

    protected fun syncMap(id: String, node: RedisApi): SyncMap<String, String> {
        return started(
            RedisComponentProvider.instance.createSyncMap(
                id = id,
                keyCodec = StringBinaryCodec,
                valueCodec = StringBinaryCodec,
                ttl = SyncMap.DEFAULT_TTL,
                api = node,
            ),
        )
    }

    protected fun <L> SyncStructure<L>.record(): Deliveries<L> {
        val deliveries = LinkedBlockingQueue<Delivery<L>>()
        addListener { change -> deliveries.add(Delivery(change, Thread.currentThread())) }

        return deliveries
    }

    protected fun <L> Deliveries<L>.next(): Delivery<L> {
        val delivery = poll(10, TimeUnit.SECONDS)
        assertNotNull(delivery, "no change was delivered within 10 seconds")

        return delivery
    }

    protected fun BlockingQueue<*>.assertNoMore() {
        assertNull(poll(200, TimeUnit.MILLISECONDS), "a further change was delivered")
    }

    private fun <S : SyncStructure<*>> started(structure: S): S {
        val managed = structure as ManagedRedisComponent
        managed.init().block()
        structures.add(managed)

        return structure
    }
}
