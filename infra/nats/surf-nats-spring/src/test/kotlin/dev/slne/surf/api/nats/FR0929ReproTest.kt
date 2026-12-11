package dev.slne.surf.api.nats

import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.spring.context.PluginDescriptor
import dev.slne.surf.nats.NatsService
import dev.slne.surf.nats.embedded.NatsClientControl
import dev.slne.surf.nats.rpc.Answer
import dev.slne.surf.nats.test.proto.v1.BroadcastRequest
import dev.slne.surf.nats.test.proto.v1.FindReply
import dev.slne.surf.nats.test.proto.v1.FindRequest
import dev.slne.surf.nats.test.proto.v1.FinderService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

/**
 * A context that serves an `ALL_INSTANCES` service and also injects its interface fails the
 * refresh, because calls through the injected local bean would never reach NATS.
 */
class FR0929ReproTest {

    @NatsService(FinderService::class)
    class LocalFinder : FinderService {
        override suspend fun find(request: FindRequest): Answer<FindReply> = Answer.Unknown

        override suspend fun broadcast(request: BroadcastRequest) {}

        override suspend fun lookup(request: FindRequest): FindReply = FindReply()
    }

    class Asker(val finder: FinderService)

    private val root = AnnotationConfigApplicationContext("dev.slne.surf.api.nats.core").apply {
        SurfContexts.install(this)
    }
    private val context = AnnotationConfigApplicationContext()
    private val connected = ArrayList<NatsClientControl>()
    private val plugin = PluginDescriptor(
        name = "Fr0929 Demo",
        classLoader = javaClass.classLoader,
        source = null,
        basePackages = listOf("dev.slne.surf.api.nats.none"),
    )

    @AfterEach
    fun closeContexts() {
        context.close()
        SurfContexts.uninstall()
        root.close()
    }

    @Test
    fun `an injected ALL_INSTANCES service interface that the context serves fails the refresh`() {
        NatsContextContributor().contribute(context, plugin) { connected += it }
        context.register(LocalFinder::class.java, Asker::class.java)

        val failure = assertFailsWith<IllegalStateException> { context.refresh() }

        val message = failure.message.orEmpty()
        assertContains(message, FinderService::class.java.name)
        assertContains(message, LocalFinder::class.java.name)
        assertContains(message, "NatsClient.service<FinderService>()")
    }
}
