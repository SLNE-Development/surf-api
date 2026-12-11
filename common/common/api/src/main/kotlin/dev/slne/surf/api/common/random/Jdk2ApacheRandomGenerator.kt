package dev.slne.surf.api.common.random

import org.apache.commons.math3.random.RandomGenerator
import org.apache.commons.math3.random.RandomGeneratorFactory
import java.util.*

/**
 * Adapts a JDK [java.util.random.RandomGenerator] to Commons Math's [RandomGenerator].
 *
 * [RandomSelector] needs it because Commons Math distributions only accept their own generator
 * interface. Sampling is delegated to the JDK generator and so is thread-safe exactly when that
 * generator is.
 *
 * The [setSeed] overloads reseed only a [Random] and do nothing for any other JDK generator. A
 * reproducible sequence comes from a seeded generator passed at construction.
 *
 * @property jdk The JDK generator that serves every draw.
 */
internal class Jdk2ApacheRandomGenerator(private val jdk: java.util.random.RandomGenerator) :
    RandomGenerator {

    override fun setSeed(seed: Int) {
        if (jdk is Random) {
            jdk.setSeed(seed.toLong())
        }
    }

    override fun setSeed(seed: IntArray) {
        if (jdk is Random) {
            jdk.setSeed(RandomGeneratorFactory.convertToLong(seed))
        }
    }

    override fun setSeed(seed: Long) {
        if (jdk is Random) {
            jdk.setSeed(seed)
        }
    }

    override fun nextBytes(bytes: ByteArray) {
        jdk.nextBytes(bytes)
    }

    override fun nextInt(): Int {
        return jdk.nextInt()
    }

    override fun nextInt(n: Int): Int {
        return jdk.nextInt(n)
    }

    override fun nextLong(): Long {
        return jdk.nextLong()
    }

    override fun nextBoolean(): Boolean {
        return jdk.nextBoolean()
    }

    override fun nextFloat(): Float {
        return jdk.nextFloat()
    }

    override fun nextDouble(): Double {
        return jdk.nextDouble()
    }

    override fun nextGaussian(): Double {
        return jdk.nextGaussian()
    }
}

internal fun java.util.random.RandomGenerator.toApache(): RandomGenerator {
    return Jdk2ApacheRandomGenerator(this)
}
