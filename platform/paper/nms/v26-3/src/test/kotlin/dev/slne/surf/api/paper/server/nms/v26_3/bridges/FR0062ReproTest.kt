package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import dev.slne.surf.api.paper.nms.common.PlayerDataEditGuard
import io.mockk.mockk
import kotlinx.coroutines.*
import net.minecraft.SharedConstants
import net.minecraft.server.Bootstrap
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.ServerGamePacketListenerImpl
import net.minecraft.util.FutureChain
import org.bukkit.craftbukkit.entity.CraftPlayer
import sun.misc.Unsafe
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * FR-0062: `runOnChatMessageChain` must never leave the connection's chat chain poisoned or
 * stalled.
 */
class FR0062ReproTest {

    private val bridge = V26_3SurfPaperNmsPlayerBridgeImpl(PlayerDataEditGuard(mockk(), mockk()))

    @BeforeTest
    fun bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
    }

    @Test
    fun `a block that ends with a CancellationException does not stop later chat links`() {
        val chain = FutureChain(Runnable::run)
        val player = playerWithChain(chain)
        val scope = CoroutineScope(Dispatchers.Unconfined)

        bridge.runOnChatMessageChain(player, scope) {
            withTimeout(1) { delay(10_000) }
        }

        assertTrue(
            laterLinkRuns(chain),
            "a link appended after a timed-out block must run, but the chain is poisoned",
        )
    }

    @Test
    fun `an already cancelled scope does not stall later chat links`() {
        val chain = FutureChain(Runnable::run)
        val player = playerWithChain(chain)
        val cancelledScope = CoroutineScope(Dispatchers.Unconfined + Job().apply { cancel() })

        bridge.runOnChatMessageChain(player, cancelledScope) { }

        assertTrue(
            laterLinkRuns(chain),
            "a link appended after a block on a cancelled scope must run, but the chain stalls",
        )
    }

    @Test
    fun `a scope cancelled while the block runs does not stop later chat links`() {
        val chain = FutureChain(Runnable::run)
        val player = playerWithChain(chain)
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())

        bridge.runOnChatMessageChain(player, scope) { awaitCancellation() }
        scope.cancel()

        assertTrue(
            laterLinkRuns(chain),
            "a link appended after a block cancelled with its scope must run",
        )
    }

    @Test
    fun `a dispatcher that refuses the block does not stall later chat links`() {
        val chain = FutureChain(Runnable::run)
        val player = playerWithChain(chain)

        bridge.runOnChatMessageChain(player, CoroutineScope(RefusingDispatcher)) { }

        assertTrue(
            laterLinkRuns(chain),
            "a link appended after a block its dispatcher refused must run",
        )
    }

    @Test
    fun `a later chat link waits until the block completes`() {
        val chain = FutureChain(Runnable::run)
        val player = playerWithChain(chain)
        val blockGate = CompletableDeferred<Unit>()

        bridge.runOnChatMessageChain(player, CoroutineScope(Dispatchers.Unconfined)) {
            blockGate.await()
        }
        val laterLink = appendLaterLink(chain)

        assertFalse(
            laterLink.await(200, TimeUnit.MILLISECONDS),
            "a link appended after a running block must wait for it",
        )

        blockGate.complete(Unit)

        assertTrue(
            laterLink.await(2, TimeUnit.SECONDS),
            "the link must run once the block completes",
        )
    }

    @Test
    fun `a failing block neither stops later chat links nor cancels the scope`() {
        val chain = FutureChain(Runnable::run)
        val player = playerWithChain(chain)
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        var hasSecondBlockRun = false

        bridge.runOnChatMessageChain(player, scope) { error("block failed") }

        assertTrue(laterLinkRuns(chain), "a link appended after a failed block must run")

        bridge.runOnChatMessageChain(player, scope) { hasSecondBlockRun = true }

        assertTrue(hasSecondBlockRun, "a block on the same scope must run after a failed block")
    }

    @Test
    fun `control a normal block keeps the chain running`() {
        val chain = FutureChain(Runnable::run)
        val player = playerWithChain(chain)

        bridge.runOnChatMessageChain(player, CoroutineScope(Dispatchers.Unconfined)) { }

        assertTrue(laterLinkRuns(chain), "a link appended after a normal block must run")
    }

    private fun laterLinkRuns(chain: FutureChain): Boolean {
        return appendLaterLink(chain).await(2, TimeUnit.SECONDS)
    }

    private fun appendLaterLink(chain: FutureChain): CountDownLatch {
        val ran = CountDownLatch(1)
        chain.append(CompletableFuture.completedFuture(Unit)) { ran.countDown() }

        return ran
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

    private inline fun <reified T : Any> allocate(): T {
        val unsafeField = Unsafe::class.java.getDeclaredField("theUnsafe")
        unsafeField.isAccessible = true
        val unsafe = unsafeField.get(null) as Unsafe

        return unsafe.allocateInstance(T::class.java) as T
    }

    private fun setField(target: Any, name: String, value: Any) {
        var type: Class<*>? = target.javaClass

        while (type != null) {
            val field = type.declaredFields.firstOrNull { field -> field.name == name }

            if (field != null) {
                field.isAccessible = true
                field.set(target, value)
                return
            }

            type = type.superclass
        }

        error("No field $name on ${target.javaClass}")
    }

    private object RefusingDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            throw IllegalStateException("The dispatcher is closed.")
        }
    }
}
