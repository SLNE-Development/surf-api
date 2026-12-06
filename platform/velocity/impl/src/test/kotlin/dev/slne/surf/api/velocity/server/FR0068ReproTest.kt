package dev.slne.surf.api.velocity.server

import dev.slne.surf.api.spring.SurfLifecycle
import dev.slne.surf.api.spring.context.PluginContext
import dev.slne.surf.api.spring.context.PluginDescriptor
import dev.slne.surf.api.spring.context.SurfContextManager
import dev.slne.surf.api.spring.context.surfCoroutineScope
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.support.registerBean
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.assertNotNull
import com.velocitypowered.api.event.Continuation as EventContinuation

/**
 * Guards FR-0068: a suspending `@Subscribe` handler, and with it the enable and disable phases that
 * [VelocityMain] runs from such handlers, runs in a coroutine with a dispatcher and a job and
 * resumes on that dispatcher after it suspended on another thread.
 */
class FR0068ReproTest {

    private val classLoader = javaClass.classLoader
    private val root = AnnotationConfigApplicationContext().apply { refresh() }
    private val contexts = SurfContextManager(root) { false }

    @AfterEach
    fun closeContexts() {
        contexts.closeAll()
        root.close()
    }

    @Test
    fun `a suspending handler keeps a dispatcher after it suspended on another thread`() {
        val observed = CompletableFuture<ObservedContext>()

        runAsEventTask {
            withContext(Dispatchers.IO) {}
            observed.complete(observeContext())
        }

        val context = observed.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertNotNull(
            context.interceptor,
            "the handler continued without a ContinuationInterceptor, on ${context.threadName}",
        )
        assertNotNull(context.job, "the handler runs without a Job of its own")
    }

    @Test
    fun `a plugin's enable hook keeps a dispatcher after an earlier plugin's hook suspended`() {
        val first = startPlugin("fr0068-first") { withContext(Dispatchers.IO) {} }
        val observed = CompletableFuture<ObservedContext>()
        val second = startPlugin("fr0068-second") { observed.complete(observeContext()) }

        runAsEventTask {
            first.enable()
            second.enable()
        }

        val context = observed.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertNotNull(
            context.interceptor,
            "the second plugin's enable hook ran without a ContinuationInterceptor, " +
                "on ${context.threadName}",
        )
    }

    private fun startPlugin(name: String, enableHook: suspend () -> Unit): PluginContext {
        val descriptor = PluginDescriptor(
            name = name,
            classLoader = classLoader,
            source = null,
            basePackages = listOf("fr0068.without.components"),
        )
        val scope = surfCoroutineScope(name, classLoader, Dispatchers.Default)

        return contexts.start(descriptor, scope) { context ->
            context.registerBean<SurfLifecycle>("enableHook") {
                object : SurfLifecycle {
                    override suspend fun onEnable() {
                        enableHook()
                    }
                }
            }
        }
    }

    /**
     * Runs [block] the way [SuspendingEventHandler] runs a suspending `@Subscribe` method.
     */
    private fun runAsEventTask(block: suspend () -> Unit) {
        val finished = CompletableFuture<Unit>()
        val continuation = mockk<EventContinuation>()
        every { continuation.resume() } answers { finished.complete(Unit) }
        every { continuation.resumeWithException(any()) } answers {
            finished.completeExceptionally(firstArg())
        }

        val scope = surfCoroutineScope("fr0068-handler", classLoader, Dispatchers.Default)
        val task = suspendingEventTask(scope, block)
        task.execute(continuation)

        finished.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    private suspend fun observeContext(): ObservedContext {
        val context = currentCoroutineContext()

        return ObservedContext(
            interceptor = context[ContinuationInterceptor],
            job = context[Job],
            threadName = Thread.currentThread().name,
        )
    }

    private class ObservedContext(
        val interceptor: ContinuationInterceptor?,
        val job: Job?,
        val threadName: String,
    )

    private companion object {
        const val TIMEOUT_SECONDS = 20L
    }
}
