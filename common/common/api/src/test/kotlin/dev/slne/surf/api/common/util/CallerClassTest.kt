package dev.slne.surf.api.common.util

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class CallerClassTest {

    private val caller = CallerClassCaller()
    private val probe = CallerClassProbe()

    private val loggedClasses = ArrayList<Class<*>>()
    private val loggedNames = ArrayList<String>()
    private lateinit var scope: CoroutineScope

    @BeforeEach
    fun captureLoggers() {
        mockkStatic(ComponentLogger::class)
        every { ComponentLogger.logger(any<Class<*>>()) } answers {
            loggedClasses.add(firstArg())
            mockk(relaxed = true)
        }
        every { ComponentLogger.logger(any<String>()) } answers {
            loggedNames.add(firstArg())
            mockk(relaxed = true)
        }
        scope = CoroutineScope(Job())
    }

    @AfterEach
    fun release() {
        scope.cancel()
        unmockkStatic(ComponentLogger::class)
    }

    @Test
    fun `no-arg overload resolves the immediate caller`() {
        assertEquals(CallerClassCaller::class.java, caller.noArg())
    }

    @Test
    fun `depth zero resolves the immediate caller`() {
        assertEquals(CallerClassCaller::class.java, caller.depthZero())
    }

    @Test
    fun `depth one resolves the caller of the immediate caller`() {
        assertEquals(CallerClassTest::class.java, caller.depthOne())
    }

    @Test
    fun `both overloads agree when the probe is called directly`() {
        assertEquals(CallerClassTest::class.java, probe.viaNoArg())
        assertEquals(CallerClassTest::class.java, probe.viaDepthZero())
    }

    @Test
    fun `a default argument bridge does not change the resolved caller`() {
        assertEquals(CallerClassCaller::class.java, caller.defaultArgument())
        assertEquals(CallerClassCaller::class.java, caller.explicitArgument())
    }

    @Test
    fun `a private helper of the calling class does not change the resolved caller`() {
        assertEquals(CallerClassCaller::class.java, caller.privateHelper())
    }

    @Test
    fun `an overload that delegates does not change the resolved caller`() {
        assertEquals(CallerClassCaller::class.java, caller.overloadDelegation())
    }

    @Test
    fun `runAtFixedRate names its logger after the caller with every argument explicit`() {
        probe.fixedRate(scope)

        assertLoggedProbe()
    }

    @Test
    fun `runAtFixedRate names its logger after the caller with default arguments`() {
        probe.fixedRateWithDefaults(scope)

        assertLoggedProbe()
    }

    @Test
    fun `runWithFixedDelay names its logger after the caller with every argument explicit`() {
        probe.fixedDelay(scope)

        assertLoggedProbe()
    }

    @Test
    fun `runWithFixedDelay names its logger after the caller with default arguments`() {
        probe.fixedDelayWithDefaults(scope)

        assertLoggedProbe()
    }

    @Test
    fun `runUntil short overload names its logger after the caller`() {
        probe.untilWithShortOverload(scope)

        assertLoggedProbe()
    }

    @Test
    fun `runUntil short overload names its logger after the caller with a default delay`() {
        probe.untilWithShortOverloadDefaults(scope)

        assertLoggedProbe()
    }

    @Test
    fun `runUntil full overload names its logger after the caller`() {
        probe.untilWithFullOverload(scope)

        assertLoggedProbe()
    }

    private fun assertLoggedProbe() {
        assertEquals(listOf<Class<*>>(CallerClassProbe::class.java), loggedClasses)
        assertEquals(emptyList(), loggedNames)
    }
}
