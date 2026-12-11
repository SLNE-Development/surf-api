package dev.slne.surf.api.minestom.coroutine

import kotlinx.coroutines.*
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.Entity
import net.minestom.server.entity.EntityType
import net.minestom.server.instance.Instance
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds

@EnvTest
class DelayTicksTest {

    @Test
    fun `a tick is 50 milliseconds`() {
        assertEquals(0.milliseconds, 0.ticks)
        assertEquals(50.milliseconds, 1.ticks)
        assertEquals(150.milliseconds, 3.ticks)
        assertEquals(1_000.milliseconds, 20.ticks)
    }

    @Test
    fun `main waits n ticks of the server scheduler`(env: Env) {
        val scope = CoroutineScope(Job())

        try {
            val job = launchWaiting(scope, MinestomDispatchers.Main, ticks = 3)

            repeat(2) { env.tick() }
            assertFalse(job.isCompleted)

            env.tick()
            assertTrue(job.isCompleted)
            assertFalse(job.isCancelled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a coroutine on another dispatcher waits on the server scheduler`(env: Env) {
        val scope = CoroutineScope(Job())

        try {
            val job = launchWaiting(scope, Dispatchers.Default, ticks = 2)

            env.tick()
            assertFalse(job.isCompleted)

            env.tick()
            joinWithTimeout(job)
            assertFalse(job.isCancelled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `waiting for no tick returns at once and a negative count fails`() {
        val scope = CoroutineScope(Job() + CoroutineExceptionHandler { _, _ -> })

        try {
            val zero = launchWaiting(scope, MinestomDispatchers.Main, ticks = 0)
            val negative = launchWaiting(scope, MinestomDispatchers.Main, ticks = -1)

            assertTrue(zero.isCompleted)
            assertFalse(zero.isCancelled)
            assertTrue(negative.isCancelled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `cancelling the waiting coroutine ends the wait`(env: Env) {
        val scope = CoroutineScope(Job())

        try {
            val job = launchWaiting(scope, MinestomDispatchers.Main, ticks = 3)

            job.cancel()
            repeat(4) { env.tick() }

            assertTrue(job.isCancelled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `an entity waits n ticks of its own scheduler`(env: Env) {
        val instance = env.createFlatInstance()
        val scope = CoroutineScope(Job())

        try {
            val zombie = zombieIn(instance)
            val job = scope.launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) {
                zombie.delayTicks(3)
            }

            repeat(2) { env.tick() }
            assertFalse(job.isCompleted)

            env.tick()
            joinWithTimeout(job)
            assertFalse(job.isCancelled)
        } finally {
            scope.cancel()
            env.destroyInstance(instance)
        }
    }

    @Test
    fun `an entity wait is cancelled when the entity is removed`(env: Env) {
        val instance = env.createFlatInstance()
        val scope = CoroutineScope(Job())

        try {
            val zombie = zombieIn(instance)
            val job = scope.async(Dispatchers.Default, CoroutineStart.UNDISPATCHED) {
                zombie.delayTicks(5)
            }

            zombie.remove()
            repeat(3) { env.tick() }

            joinWithTimeout(job)
            assertTrue(job.isCancelled)
        } finally {
            scope.cancel()
            env.destroyInstance(instance)
        }
    }

    @Test
    fun `an entity that is already removed cannot be waited on`(env: Env) {
        val instance = env.createFlatInstance()
        val scope = CoroutineScope(Job() + CoroutineExceptionHandler { _, _ -> })

        try {
            val zombie = zombieIn(instance)
            zombie.remove()

            val job = scope.launch(Dispatchers.Default) { zombie.delayTicks(1) }
            joinWithTimeout(job)

            assertTrue(job.isCancelled)
        } finally {
            scope.cancel()
            env.destroyInstance(instance)
        }
    }

    private fun launchWaiting(scope: CoroutineScope, context: CoroutineContext, ticks: Int): Job {
        return scope.launch(context, CoroutineStart.UNDISPATCHED) { delayTicks(ticks) }
    }

    private fun joinWithTimeout(job: Job) {
        runBlocking {
            withTimeout(TIMEOUT) { job.join() }
        }
    }

    private fun zombieIn(instance: Instance): Entity {
        return Entity(EntityType.ZOMBIE).also { it.setInstance(instance, Pos.ZERO).join() }
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
