package dev.slne.surf.api.common.random

import kotlinx.coroutines.flow.Flow
import org.apache.commons.math3.distribution.EnumeratedDistribution
import org.apache.commons.math3.util.Pair
import java.util.AbstractMap.SimpleImmutableEntry
import java.util.concurrent.ThreadLocalRandom
import java.util.random.RandomGenerator

internal class RandomSelectorImpl<E>(
    randomGenerator: RandomGenerator?,
    elements: List<Map.Entry<E, Double>>,
) : RandomSelector<E> {
    private val distribution: EnumeratedDistribution<E>
    private val random = randomGenerator ?: ThreadLocalRandomGenerator

    init {
        require(elements.isNotEmpty()) { "RandomSelector must have at least one element." }

        val pmf = elements.map { Pair.create(it.key, it.value) }
        distribution = EnumeratedDistribution(random.toApache(), pmf)
    }

    override fun pick(): E {
        return distribution.sample()
    }

    override fun pickOrNull(successRate: Double): E? {
        require(successRate in 0.0..1.0) {
            "Success rate must be between 0.0 and 1.0, got $successRate."
        }

        return if (random.nextDouble() < successRate) {
            pick()
        } else {
            null
        }
    }

    override fun flow(): Flow<E> {
        return kotlinx.coroutines.flow.flow {
            while (true) {
                emit(pick())
            }
        }
    }

    override fun flowOrNull(successRate: Double): Flow<E?> {
        return kotlinx.coroutines.flow.flow {
            require(successRate in 0.0..1.0) {
                "Success rate must be between 0.0 and 1.0, got $successRate."
            }

            while (true) {
                emit(pickOrNull(successRate))
            }
        }
    }

    override fun sequence(): Sequence<E> {
        return generateSequence {
            pick()
        }
    }

    override fun sequenceOrNull(successRate: Double): Sequence<E?> {
        require(successRate in 0.0..1.0) {
            "Success rate must be between 0.0 and 1.0, got $successRate."
        }

        return generateSequence {
            pickOrNull(successRate)
        }
    }

    companion object {
        fun <E> fromIterable(
            iterable: Iterable<E>,
            randomGenerator: RandomGenerator?,
        ): RandomSelectorImpl<E> {
            val elements = iterable.map { SimpleImmutableEntry(it, 1.0) }

            return RandomSelectorImpl(randomGenerator, elements)
        }

        fun <E> fromWeightedIterable(
            iterable: Iterable<E>,
            weighter: Weighter<E>,
            randomGenerator: RandomGenerator?,
        ): RandomSelectorImpl<E> {
            val elements = iterable.map { element ->
                val weight = weighter(element)
                require(weight > 0) {
                    "Weight must be greater than 0, got $weight for element $element."
                }
                require(weight.isFinite()) {
                    "Weight must be finite, got $weight for element $element."
                }
                SimpleImmutableEntry(element, weight)
            }

            return RandomSelectorImpl(randomGenerator, elements)
        }

        suspend fun <E> fromFlow(
            flow: Flow<E>,
            weighter: Weighter<E>,
            randomGenerator: RandomGenerator?,
        ): RandomSelectorImpl<E> {
            val elements = mutableListOf<Map.Entry<E, Double>>()

            flow.collect { element ->
                val weight = weighter(element)
                require(weight > 0) {
                    "Weight must be greater than 0, got $weight for element $element."
                }
                require(weight.isFinite()) {
                    "Weight must be finite, got $weight for element $element."
                }
                elements.add(SimpleImmutableEntry(element, weight))
            }

            return RandomSelectorImpl(randomGenerator, elements)
        }
    }
}

/**
 * Default generator of [RandomSelector].
 *
 * Every call resolves [ThreadLocalRandom.current] on the calling thread, so one instance is safe
 * to share. Holding the result of a single `ThreadLocalRandom.current()` call instead would give
 * every thread that never called it the same sequence.
 */
internal object ThreadLocalRandomGenerator : RandomGenerator {
    override fun nextLong(): Long = ThreadLocalRandom.current().nextLong()
    override fun nextInt(): Int = ThreadLocalRandom.current().nextInt()
    override fun nextDouble(): Double = ThreadLocalRandom.current().nextDouble()
}
