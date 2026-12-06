package dev.slne.surf.api.common.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * Calls the caller-sensitive helpers of `dev.slne.surf.api.common.util`. The tests assert that the
 * helpers resolve this class, so it must not be the test class.
 */
class CallerClassProbe {

    fun viaNoArg(): Class<*>? = getCallerClass()

    fun viaDepthZero(): Class<*>? = getCallerClass(0)

    fun viaDepthOne(): Class<*>? = getCallerClass(1)

    fun viaDefaultArgument(unused: Int = 0): Class<*>? = getCallerClass(0)

    fun viaPrivateHelper(): Class<*>? = resolveInHelper()

    fun viaOverloadDelegation(): Class<*>? = viaOverloadDelegation(0)

    private fun viaOverloadDelegation(unused: Int): Class<*>? = getCallerClass()

    private fun resolveInHelper(): Class<*>? = getCallerClass(0)

    fun fixedRate(scope: CoroutineScope): Job {
        return scope.runAtFixedRate(
            period = 1.hours,
            initialDelay = Duration.ZERO,
            catchExceptions = true,
            taskName = null,
            block = {},
        )
    }

    fun fixedRateWithDefaults(scope: CoroutineScope): Job {
        return scope.runAtFixedRate(period = 1.hours) {}
    }

    fun fixedDelay(scope: CoroutineScope): Job {
        return scope.runWithFixedDelay(
            delay = 1.hours,
            initialDelay = Duration.ZERO,
            catchExceptions = true,
            taskName = null,
            block = {},
        )
    }

    fun fixedDelayWithDefaults(scope: CoroutineScope): Job {
        return scope.runWithFixedDelay(delay = 1.hours) {}
    }

    fun untilWithShortOverload(scope: CoroutineScope): Job {
        return scope.runUntil(
            delay = 1.hours,
            initialDelay = Duration.ZERO,
            predicate = { false },
            block = {},
        )
    }

    fun untilWithShortOverloadDefaults(scope: CoroutineScope): Job {
        return scope.runUntil(delay = 1.hours, predicate = { false }, block = {})
    }

    fun untilWithFullOverload(scope: CoroutineScope): Job {
        return scope.runUntil(
            delay = 1.hours,
            initialDelay = Duration.ZERO,
            catchExceptions = false,
            predicate = { false },
            taskName = null,
            block = {},
        )
    }
}

/**
 * Calls [CallerClassProbe], so the probe has a caller that is neither the test class nor the probe.
 */
class CallerClassCaller(private val probe: CallerClassProbe = CallerClassProbe()) {

    fun noArg(): Class<*>? = probe.viaNoArg()

    fun depthZero(): Class<*>? = probe.viaDepthZero()

    fun depthOne(): Class<*>? = probe.viaDepthOne()

    fun defaultArgument(): Class<*>? = probe.viaDefaultArgument()

    fun explicitArgument(): Class<*>? = probe.viaDefaultArgument(7)

    fun privateHelper(): Class<*>? = probe.viaPrivateHelper()

    fun overloadDelegation(): Class<*>? = probe.viaOverloadDelegation()
}
