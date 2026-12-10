package dev.slne.surf.api.minestom.inventory.framework.view.pagination

import dev.slne.surf.api.inventory.framework.internal.ViewerThread
import dev.slne.surf.api.inventory.framework.internal.ViewerThreadPages
import me.devnatan.inventoryframework.context.Context
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import net.minestom.server.entity.Player
import java.util.concurrent.CompletableFuture

private val LOGGER = ComponentLogger.logger()

/**
 * Wraps [source] so that Inventory Framework renders its page on the thread that owns the viewer
 * of [context], the next tick of the viewer's own scheduler.
 *
 * A failed or cancelled [source] shows an empty page and is logged. A shared context delivers on
 * the scheduler of its first viewer.
 *
 * @see ViewerThreadPages.deliver
 */
internal fun <T> deliverOnViewerThread(
    context: Context,
    source: CompletableFuture<Iterable<T>>,
): CompletableFuture<Iterable<T>> {
    return deliverOnThreadOf(context, context.allPlayers.firstOrNull(), source)
}

/**
 * Wraps [source] so that its page is completed on the next tick of [viewer]'s scheduler.
 *
 * [owner] identifies the view session for [ViewerThreadPages.cancel]. Without a [viewer], or once
 * the viewer is offline or removed, no page is delivered.
 */
internal fun <T> deliverOnThreadOf(
    owner: Any,
    viewer: Player?,
    source: CompletableFuture<Iterable<T>>,
): CompletableFuture<Iterable<T>> {
    return ViewerThreadPages.deliver(owner, source, MinestomViewerThread(viewer)) { failure ->
        LOGGER.warn("An asynchronous pagination source failed; the page stays empty", failure)
    }
}

/**
 * The scheduler of [player]. A task of a removed player never runs, because its scheduler is
 * processed only while it is in an instance.
 */
private class MinestomViewerThread(private val player: Player?) : ViewerThread {

    override val isPresent: Boolean
        get() = player?.isOnline == true && !player.isRemoved

    override fun execute(task: Runnable) {
        val viewer = player ?: return

        if (viewer.isRemoved) return

        viewer.scheduler().scheduleNextTick(task)
    }
}
