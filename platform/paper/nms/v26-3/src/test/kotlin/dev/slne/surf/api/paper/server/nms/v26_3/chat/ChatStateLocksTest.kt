package dev.slne.surf.api.paper.server.nms.v26_3.chat

import net.minecraft.network.chat.LastSeenMessagesValidator
import net.minecraft.network.chat.MessageSignatureCache
import java.lang.management.ManagementFactory
import java.lang.management.ThreadInfo
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds

/**
 * Checks the acquisition order of [withChatStateLocks] against the order the server uses while it
 * delivers signed chat: message signature cache first, last-seen validator inside it.
 */
class ChatStateLocksTest {

    private val threads = ManagementFactory.getThreadMXBean()
    private val messageSignatureCache = MessageSignatureCache.createDefault()
    private val lastSeenMessages = LastSeenMessagesValidator(LAST_SEEN_COUNT)

    @Test
    fun `waits for the signature cache without holding the last-seen validator`() {
        val observation = AtomicReference<ThreadInfo>()
        val bridgeThread = thread(start = false, isDaemon = true, name = "chat-bridge") {
            withChatStateLocks(messageSignatureCache, lastSeenMessages) {}
        }
        val serverThread = thread(isDaemon = true, name = "chat-server") {
            synchronized(messageSignatureCache) {
                bridgeThread.start()

                val info = awaitBlocked(bridgeThread) ?: return@thread
                observation.set(info)

                if (!info.holdsLastSeenValidator()) {
                    synchronized(lastSeenMessages) {}
                }
            }
        }

        serverThread.join(BLOCKED_TIMEOUT.inWholeMilliseconds)
        bridgeThread.join(BLOCKED_TIMEOUT.inWholeMilliseconds)

        val info = assertNotNull(
            observation.get(),
            "The bridge thread never blocked on the signature cache.",
        )
        assertEquals(MessageSignatureCache::class.java.name, info.lockInfo?.className)
        assertFalse(
            info.holdsLastSeenValidator(),
            "The bridge thread held the last-seen validator while it waited for the cache.",
        )
        assertFalse(serverThread.isAlive, "The server thread did not finish.")
        assertFalse(bridgeThread.isAlive, "The bridge thread did not finish.")
    }

    @Test
    fun `survives concurrent server-order locking`() {
        val workers = listOf(
            repeatOnThread("chat-server") {
                synchronized(messageSignatureCache) {
                    synchronized(lastSeenMessages) {}
                }
            },
            repeatOnThread("chat-bridge") {
                withChatStateLocks(messageSignatureCache, lastSeenMessages) {}
            },
            repeatOnThread("chat-netty") {
                synchronized(lastSeenMessages) {}
            },
        )
        val deadline = System.nanoTime() + CONCURRENT_TIMEOUT.inWholeNanoseconds

        for (worker in workers) {
            val remainingMillis = (deadline - System.nanoTime()) / NANOS_PER_MILLI
            worker.join(remainingMillis.coerceAtLeast(1))
        }

        assertNull(threads.findDeadlockedThreads(), "The chat locks deadlocked.")
        assertTrue(workers.none { worker -> worker.isAlive }, "A worker did not finish in time.")
    }

    private fun awaitBlocked(thread: Thread): ThreadInfo? {
        val deadline = System.nanoTime() + BLOCKED_TIMEOUT.inWholeNanoseconds

        while (System.nanoTime() < deadline) {
            val info = threads.getThreadInfo(longArrayOf(thread.threadId()), true, false).single()
            if (info?.threadState == Thread.State.BLOCKED) return info

            Thread.sleep(POLL_MILLIS)
        }

        return null
    }

    private fun ThreadInfo.holdsLastSeenValidator(): Boolean {
        return lockedMonitors.any { monitor ->
            monitor.className == LastSeenMessagesValidator::class.java.name
        }
    }

    private fun repeatOnThread(name: String, round: () -> Unit): Thread {
        return thread(isDaemon = true, name = name) {
            repeat(ROUNDS) { round() }
        }
    }

    private companion object {
        const val LAST_SEEN_COUNT = 20
        const val ROUNDS = 10_000
        const val POLL_MILLIS = 5L
        const val NANOS_PER_MILLI = 1_000_000L
        val BLOCKED_TIMEOUT = 5.seconds
        val CONCURRENT_TIMEOUT = 10.seconds
    }
}
