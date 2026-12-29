package dev.slne.surf.api.velocity.server.spring

import com.velocitypowered.api.plugin.PluginContainer
import com.velocitypowered.api.plugin.PluginDescription
import com.velocitypowered.api.proxy.ProxyServer
import dev.slne.surf.api.velocity.server.command.velocityCommandLabels
import dev.slne.surf.api.velocity.server.suspendingEventTask
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import scopetest.ScopeTestDisableGate
import scopetest.ScopeTestPlugin
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds
import com.velocitypowered.api.event.Continuation as EventContinuation

class VelocitySpringRuntimeScopeTest {

    private val root = AnnotationConfigApplicationContext().apply { refresh() }
    private val pluginsDirectory = createTempDirectory("surf-velocity-plugins")
    private val runtime = VelocitySpringRuntime(
        mockk<ProxyServer>(relaxed = true),
        root,
        pluginsDirectory,
        velocityCommandLabels(),
    )

    @AfterEach
    fun closeRuntime() {
        runtime.closePlugins()
        root.close()
        pluginsDirectory.toFile().deleteRecursively()
    }

    @Test
    fun `a listener of a loaded plugin runs in that plugin's scope`() {
        val plugin = ScopeTestPlugin()
        runtime.load(plugin, container("scope-plugin"))

        val scope = runtime.coroutineScopeOf(plugin)

        assertNotNull(scope)
        assertSame(scope, runtime.coroutineScopeOf(object {}))
    }

    @Test
    fun `a listener of no loaded plugin has no plugin scope`() {
        assertNull(runtime.coroutineScopeOf(Any()))
    }

    @Test
    fun `a plugin whose disable hooks run still resolves to its own scope`() = runBlocking {
        val plugin = ScopeTestPlugin()
        runtime.load(plugin, container("scope-plugin"))
        val scope = runtime.coroutineScopeOf(plugin)
        val gate = ScopeTestDisableGate()
        ScopeTestDisableGate.armed = gate

        try {
            val disabling = launch(Dispatchers.Default) { runtime.disablePlugins() }
            withTimeout(10.seconds) { gate.entered.await() }

            assertSame(scope, runtime.coroutineScopeOf(plugin))

            gate.released.complete(Unit)
            disabling.join()
        } finally {
            ScopeTestDisableGate.armed = null
        }
    }

    @Test
    fun `a disabled plugin's listener resolves to a cancelled scope`() = runBlocking {
        val plugin = ScopeTestPlugin()
        runtime.load(plugin, container("scope-plugin"))
        val scope = runtime.coroutineScopeOf(plugin)

        runtime.disablePlugins()

        val disabledScope = assertNotNull(runtime.coroutineScopeOf(plugin))
        assertSame(scope, disabledScope)
        assertFalse(disabledScope.isActive)
    }

    @Test
    fun `a suspending handler of a disabled plugin does not run and completes its event`() =
        runBlocking {
            val plugin = ScopeTestPlugin()
            runtime.load(plugin, container("scope-plugin"))
            runtime.disablePlugins()

            val ran = AtomicInteger()
            val completed = CompletableFuture<Unit>()
            val continuation = mockk<EventContinuation>()
            every { continuation.resume() } answers { completed.complete(Unit) }
            every { continuation.resumeWithException(any()) } answers {
                completed.completeExceptionally(firstArg())
            }
            val scope = assertNotNull(runtime.coroutineScopeOf(plugin))

            suspendingEventTask(scope) { ran.incrementAndGet() }.execute(continuation)

            completed.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            assertEquals(0, ran.get())
            verify(exactly = 1) { continuation.resume() }
        }

    private fun container(id: String): PluginContainer {
        val description = mockk<PluginDescription>()
        every { description.id } returns id
        every { description.dependencies } returns emptyList()
        every { description.providedIds } returns emptySet()

        val container = mockk<PluginContainer>()
        every { container.description } returns description

        return container
    }

    private companion object {
        const val TIMEOUT_SECONDS = 20L
    }
}
