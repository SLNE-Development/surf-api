package dev.slne.surf.api.common.random

import java.lang.reflect.Modifier
import java.util.*
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RandomSelectorTest {

    @Test
    fun `public factories name no Apache type`() {
        val signatureTypes = RandomSelector.Companion::class.java.declaredMethods
            .filter { Modifier.isPublic(it.modifiers) }
            .flatMap { it.parameterTypes.toList() + it.returnType }

        val apacheTypes = signatureTypes.filter { it.name.startsWith("org.apache.") }

        assertEquals(emptyList(), apacheTypes)
    }

    @Test
    fun `shared selector without a generator survives parallel draws`() {
        val elements = (0 until THREAD_COUNT * 100).toList()
        val selector = RandomSelector.fromWeightedIterable(
            iterable = elements,
            weighter = { 1.0 },
        )
        val barrier = CyclicBarrier(THREAD_COUNT)
        val executor = Executors.newFixedThreadPool(THREAD_COUNT)

        try {
            val futures = (0 until THREAD_COUNT).map {
                executor.submit<List<Int>> {
                    barrier.await()
                    List(DRAWS_PER_THREAD) { selector.pick() }
                }
            }

            val draws = futures.map { future -> future.get(30, TimeUnit.SECONDS) }

            assertTrue(draws.all { picks -> elements.containsAll(picks) })
            assertEquals(THREAD_COUNT, draws.toSet().size)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `shared selector gives every fresh thread its own sequence`() {
        val selector = RandomSelector.fromIterable((0 until 1_000_000).toList())
        val sequences = (0 until THREAD_COUNT).map {
            var sequence = emptyList<Int>()
            val thread = Thread { sequence = List(DRAWS_PER_THREAD) { selector.pick() } }

            thread.start()
            thread.join()
            sequence
        }

        assertEquals(THREAD_COUNT, sequences.toSet().size)
    }

    @Test
    fun `selectors built with equally seeded generators pick the same elements`() {
        val elements = (0 until 1_000).toList()
        val first = RandomSelector.fromIterable(elements, SplittableRandom(SEED))
        val second = RandomSelector.fromIterable(elements, SplittableRandom(SEED))
        val other = RandomSelector.fromIterable(elements, SplittableRandom(SEED + 1))

        val firstPicks = first.sequence().take(DRAWS_PER_THREAD).toList()

        assertEquals(firstPicks, second.sequence().take(DRAWS_PER_THREAD).toList())
        assertNotEquals(firstPicks, other.sequence().take(DRAWS_PER_THREAD).toList())
    }

    private companion object {
        const val THREAD_COUNT = 8
        const val DRAWS_PER_THREAD = 64
        const val SEED = 42L
    }
}
