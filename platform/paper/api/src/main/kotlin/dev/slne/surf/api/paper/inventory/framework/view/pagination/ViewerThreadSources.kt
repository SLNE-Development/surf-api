package dev.slne.surf.api.paper.inventory.framework.view.pagination

import dev.slne.surf.api.inventory.framework.internal.ViewerThread
import dev.slne.surf.api.inventory.framework.internal.ViewerThreadPages
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.devnatan.inventoryframework.context.Context
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import org.bukkit.entity.Player
import java.util.concurrent.CompletableFuture

private val LOGGER = ComponentLogger.logger()

/**
 * Wraps [source] so that Inventory Framework renders its page on the thread that owns the viewer
 * of [context].
 *
 * A failed or cancelled [source] shows an empty page and is logged. A shared context delivers on
 * the thread of its first viewer.
 *
 * @see ViewerThreadPages.deliver
 */
internal fun <T> deliverOnViewerThread(
    dispatchers: PaperDispatchers,
    context: Context,
    source: CompletableFuture<Iterable<T>>,
): CompletableFuture<Iterable<T>> {
    return deliverOnThreadOf(dispatchers, context, context.allPlayers.firstOrNull(), source)
}

/**
 * Wraps [source] so that its page is completed on the thread that owns [viewer], reached through
 * [dispatchers].
 *
 * [owner] identifies the view session for [ViewerThreadPages.cancel]. Without a [viewer], or once
 * the viewer is offline or removed, no page is delivered.
 */
internal fun <T> deliverOnThreadOf(
    dispatchers: PaperDispatchers,
    owner: Any,
    viewer: Player?,
    source: CompletableFuture<Iterable<T>>,
): CompletableFuture<Iterable<T>> {
    val thread = PaperViewerThread(dispatchers, viewer)

    return ViewerThreadPages.deliver(owner, source, thread) { failure ->
        LOGGER.warn("An asynchronous pagination source failed; the page stays empty", failure)
    }
}

/**
 * The thread that owns [player], reached through [dispatchers].
 *
 * The hand-over is a coroutine on the entity dispatcher: it runs in place on the owning thread and
 * is skipped when the dispatcher rejects it because the player was removed.
 */
private class PaperViewerThread(
    private val dispatchers: PaperDispatchers,
    private val player: Player?,
) : ViewerThread {

    override val isPresent: Boolean
        get() = player?.isOnline == true

    override fun execute(task: Runnable) {
        val viewer = player ?: return

        CoroutineScope(dispatchers.entity(viewer)).launch { task.run() }
    }
}
