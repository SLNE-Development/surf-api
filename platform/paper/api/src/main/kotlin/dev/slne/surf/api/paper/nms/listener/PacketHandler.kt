package dev.slne.surf.api.paper.nms.listener

import dev.slne.surf.api.event.SurfEventPriority
import dev.slne.surf.api.paper.nms.NmsUseWithCaution

/**
 * Marks a method as a packet handler. The method takes one [PacketEvent] parameter.
 *
 * Ordering and cancellation follow the event bus: handlers run from [SurfEventPriority.LOWEST] to
 * [SurfEventPriority.MONITOR], and handlers of equal priority run in registration order.
 * Cancelling a packet does not stop the dispatch. The packet is dropped after the last handler,
 * unless a later handler sets [PacketEvent.isCancelled] back to `false`.
 *
 * @property priority dispatch order, defaults to [SurfEventPriority.NORMAL]
 * @property ignoreCancelled when `true`, the handler is skipped while the packet is cancelled.
 *   [SurfEventPriority.MONITOR] handlers always run and must not change the packet.
 */
@NmsUseWithCaution
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
annotation class PacketHandler(
    val priority: SurfEventPriority = SurfEventPriority.NORMAL,
    val ignoreCancelled: Boolean = true,
)
