package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import dev.slne.surf.api.paper.nms.common.PlayerDataEditGuard
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import net.minecraft.SharedConstants
import net.minecraft.server.Bootstrap
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.ServerGamePacketListenerImpl
import net.minecraft.util.FutureChain
import org.bukkit.craftbukkit.entity.CraftPlayer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `runOnChatMessageChain` against links that the server appends to the same chain from another
 * thread without synchronization, as `handleChat` does on the Netty thread.
 */
class RunOnChatMessageChainRaceTest {

    private val bridge = V26_3SurfPaperNmsPlayerBridgeImpl(PlayerDataEditGuard(mockk(), mockk()))

    @BeforeTest
    fun bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
    }

    @Test
    fun `a server link appended while the block link starts waits for the block`() {
        val executor = HookedExecutor()
        val chain = FutureChain(executor)
        val player = playerWithChain(chain)
        val blockGate = CompletableDeferred<Unit>()
        val serverLinkRan = CountDownLatch(1)
        executor.beforeFirstTask = {
            onAnotherThread { chain.append { serverLinkRan.countDown() } }
        }

        bridge.runOnChatMessageChain(player, CoroutineScope(Dispatchers.Unconfined)) {
            blockGate.await()
        }

        assertFalse(
            serverLinkRan.await(200, TimeUnit.MILLISECONDS),
            "a server link appended while the block link starts must wait for the block",
        )

        blockGate.complete(Unit)

        assertTrue(
            serverLinkRan.await(2, TimeUnit.SECONDS),
            "the server link must run once the block completes",
        )
    }

    @Test
    fun `a link appended after a concurrent server link waits for that link`() {
        val executor = HookedExecutor()
        val chain = FutureChain(executor)
        val player = playerWithChain(chain)
        val blockGate = CompletableDeferred<Unit>()
        val serverPreparation = CompletableFuture<Unit>()
        val serverLinkRan = CountDownLatch(1)
        val laterLinkRan = CountDownLatch(1)
        executor.beforeFirstTask = {
            onAnotherThread {
                chain.append(serverPreparation) { serverLinkRan.countDown() }
            }
        }

        bridge.runOnChatMessageChain(player, CoroutineScope(Dispatchers.Unconfined)) {
            blockGate.await()
        }
        blockGate.complete(Unit)
        chain.append { laterLinkRan.countDown() }

        assertFalse(
            laterLinkRan.await(200, TimeUnit.MILLISECONDS),
            "a link appended after the server link must not overtake it, " +
                "but the server link was dropped from the chain",
        )

        serverPreparation.complete(Unit)

        assertTrue(serverLinkRan.await(2, TimeUnit.SECONDS), "the server link must run")
        assertTrue(laterLinkRan.await(2, TimeUnit.SECONDS), "the later link must run")
    }

    private fun onAnotherThread(action: () -> Unit) {
        val thread = Thread(action, "server-chat-append")
        thread.start()
        thread.join()
    }

    private fun playerWithChain(chain: FutureChain): CraftPlayer {
        val connection = allocate<ServerGamePacketListenerImpl>()
        setField(connection, "chatMessageChain", chain)

        val nmsPlayer = allocate<ServerPlayer>()
        setField(nmsPlayer, "connection", connection)

        val player = allocate<CraftPlayer>()
        setField(player, "entity", nmsPlayer)

        return player
    }

    private class HookedExecutor : Executor {

        var beforeFirstTask: (() -> Unit)? = null

        override fun execute(command: Runnable) {
            val hook = beforeFirstTask
            beforeFirstTask = null
            hook?.invoke()

            command.run()
        }
    }
}
