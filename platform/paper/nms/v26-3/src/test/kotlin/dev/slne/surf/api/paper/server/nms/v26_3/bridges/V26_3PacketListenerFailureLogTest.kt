package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import dev.slne.surf.api.paper.server.nms.v26_3.bridges.RecordingFailureLog.Write
import java.lang.ref.WeakReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Suppress("ClassName")
class V26_3PacketListenerFailureLogTest {

    private val failureLog = RecordingFailureLog()
    private val cause = IllegalStateException("listener failed")

    @Test
    fun `a repeated failure of one listener and packet type is written once`() {
        val listener = Any()

        repeat(3) { failureLog.report(listener, String::class.java, cause) }

        assertEquals(listOf(Write(listener, String::class.java, cause)), failureLog.writes)
    }

    @Test
    fun `a second packet type of the same listener is written`() {
        val listener = Any()

        failureLog.report(listener, String::class.java, cause)
        failureLog.report(listener, Int::class.javaObjectType, cause)

        assertEquals(
            listOf(
                Write(listener, String::class.java, cause),
                Write(listener, Int::class.javaObjectType, cause),
            ),
            failureLog.writes,
        )
    }

    @Test
    fun `a second listener of the same packet type is written`() {
        val first = Any()
        val second = Any()

        failureLog.report(first, String::class.java, cause)
        failureLog.report(second, String::class.java, cause)

        assertEquals(
            listOf(
                Write(first, String::class.java, cause),
                Write(second, String::class.java, cause),
            ),
            failureLog.writes,
        )
    }

    @Test
    fun `a forgotten listener is written again`() {
        val listener = Any()

        failureLog.report(listener, String::class.java, cause)
        failureLog.forget(listener)
        failureLog.report(listener, String::class.java, cause)

        assertEquals(2, failureLog.writes.size)
    }

    @Test
    fun `a listener reported after it was forgotten does not stay reachable`() {
        val quietLog = object : V26_3PacketListenerFailureLog() {
            override fun write(listener: Any, packetClass: Class<*>, cause: Throwable) {
            }
        }

        val listener = reportAfterForgetting(quietLog)

        assertTrue(isCollected(listener))
    }

    private fun reportAfterForgetting(log: V26_3PacketListenerFailureLog): WeakReference<Any> {
        val listener = Any()

        log.forget(listener)
        log.report(listener, String::class.java, cause)

        return WeakReference(listener)
    }

    private fun isCollected(reference: WeakReference<Any>): Boolean {
        repeat(MAX_COLLECTIONS) {
            System.gc()

            if (reference.get() == null) return true

            Thread.sleep(COLLECTION_PAUSE_MILLIS)
        }

        return false
    }

    private companion object {
        const val MAX_COLLECTIONS = 20
        const val COLLECTION_PAUSE_MILLIS = 20L
    }
}
