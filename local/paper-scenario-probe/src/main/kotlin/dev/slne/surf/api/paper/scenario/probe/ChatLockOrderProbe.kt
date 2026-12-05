@file:OptIn(NmsUseWithCaution::class)

package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsPlayerBridge
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.withContext
import org.bukkit.Server
import java.lang.management.ManagementFactory
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * `chat-lock-order <player>`: holds the monitor of the player's message signature cache on a
 * helper thread, as the server does while it sends the player a signed chat message, and calls
 * `createChatSessionSnapshot` for the player on the player's own tick thread. While the tick
 * thread is blocked on the cache, the helper reads which monitors it holds, then releases the
 * cache and the snapshot completes.
 *
 * Replies `state=<thread state> waitingOn=<class> holds=<class>,...`, with the simple names of
 * the classes. The helper only waits for the cache and never asks for any other lock, so the
 * probe cannot deadlock.
 */
@SpringComponent
class ChatLockOrderProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val bridge: SurfPaperNmsPlayerBridge,
) : ProbeAction {

    override val name = "chat-lock-order"

    override suspend fun run(arguments: List<String>): String {
        val player = server.onlinePlayer(arguments.single())

        return withContext(dispatchers.entity(player)) {
            val tickThread = Thread.currentThread()
            val cacheHeld = CountDownLatch(1)
            val observed = AtomicReference("helper-never-observed")
            val helper = thread(name = HELPER_NAME, isDaemon = true) {
                bridge.withMessageSignatureCacheLock(player) {
                    cacheHeld.countDown()
                    observed.set(observeUntilBlocked(tickThread))
                }
            }

            check(cacheHeld.await(HOLD_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                "The helper never held the message signature cache."
            }

            bridge.createChatSessionSnapshot(player)
            helper.join(JOIN_TIMEOUT_MILLIS)

            observed.get()
        }
    }

    private fun observeUntilBlocked(tickThread: Thread): String {
        val threads = ManagementFactory.getThreadMXBean()
        val deadline = System.nanoTime() + OBSERVE_NANOS
        var description = "never-blocked"

        while (System.nanoTime() < deadline) {
            val threadIds = longArrayOf(tickThread.threadId())
            val info = threads.getThreadInfo(threadIds, true, false).single()

            if (info != null && info.threadState == Thread.State.BLOCKED) {
                val waitingOn = info.lockInfo?.className.simpleName()
                val holds = info.lockedMonitors.joinToString(",") { it.className.simpleName() }

                description = "state=${info.threadState} waitingOn=$waitingOn holds=$holds"
                break
            }

            Thread.sleep(POLL_MILLIS)
        }

        return description
    }

    private fun String?.simpleName(): String = this?.substringAfterLast('.') ?: "none"

    private companion object {
        const val HELPER_NAME = "fr0003-helper"
        const val HOLD_TIMEOUT_SECONDS = 3L
        const val JOIN_TIMEOUT_MILLIS = 3_000L
        const val POLL_MILLIS = 5L
        const val OBSERVE_NANOS = 3_000_000_000L
    }
}
