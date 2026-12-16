package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.common.invoker.InvokerMethods
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.PacketSubscription
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.NmsClientboundPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.NmsServerboundPacket
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.lang.reflect.*

/**
 * Registers the `@PacketHandler` methods of an object in a [PacketHandlerRegistry].
 *
 * A method takes one [PacketEvent] or [RawPacketEvent] parameter and returns `Unit`; it is neither
 * `suspend` nor static. It may be private, and its class need not be public. The packet type is the
 * type argument of the event, a class or the upper bound of a wildcard. A [PacketEvent] handler is
 * serverbound when the type is an [NmsServerboundPacket] and clientbound when it is an
 * [NmsClientboundPacket]. A [RawPacketEvent] handler takes its direction from [rawPacketDirection].
 * The class chain is searched up to [Any], as the event bus does.
 *
 * [register] validates every method and builds every invoker before it publishes the first
 * handler, so an invalid method leaves the registry unchanged.
 *
 * @param rawPacketDirection returns the direction of a raw packet type, or `null` if the type is
 *   neither serverbound nor clientbound; pass `null` to reject [RawPacketEvent] handlers
 */
@InternalSurfApi
@OptIn(NmsUseWithCaution::class)
class PacketHandlerDiscovery(
    private val registry: PacketHandlerRegistry,
    private val rawPacketDirection: ((packetClass: Class<*>) -> PacketDirection?)?,
) {

    /**
     * Registers every `@PacketHandler` method of [bean] for [owner].
     *
     * @param owner the owner of the handlers, see [PacketHandlerRegistry.closeOwner]
     * @param bean the object declaring the handler methods
     * @return a subscription that removes every handler of [bean]
     * @throws IllegalArgumentException if [bean] declares no handler method or one of them is
     *   invalid
     * @throws IllegalAccessException if a handler method is not accessible
     */
    fun register(owner: Any, bean: Any): PacketSubscription {
        val handlers = collectHandlers(bean.javaClass)
        require(handlers.isNotEmpty()) {
            "No @PacketHandler methods found on ${bean.javaClass.name}"
        }

        val invokers = handlers.map { PacketHandlerInvokerFactory.create(bean, it.method) }
        val subscriptions = ArrayList<PacketSubscription>(handlers.size)

        for ((index, handler) in handlers.withIndex()) {
            subscriptions += registerHandler(owner, handler, invokers[index])
        }

        return Subscriptions(subscriptions)
    }

    private fun registerHandler(
        owner: Any,
        handler: Handler,
        invoker: PacketEventInvoker,
    ): PacketSubscription {
        if (handler.isRaw) {
            @Suppress("UNCHECKED_CAST")
            return registry.registerRaw(
                owner = owner,
                direction = handler.direction,
                packetType = handler.packetType as Class<Any>,
                priority = handler.annotation.priority,
                ignoreCancelled = handler.annotation.ignoreCancelled,
                handler = invoker::invoke,
            )
        }

        @Suppress("UNCHECKED_CAST")
        return registry.register(
            owner = owner,
            direction = handler.direction,
            packetType = handler.packetType as Class<NmsPacket>,
            priority = handler.annotation.priority,
            ignoreCancelled = handler.annotation.ignoreCancelled,
            handler = invoker::invoke,
        )
    }

    private fun collectHandlers(type: Class<*>): List<Handler> {
        val handlers = ArrayList<Handler>()
        var current: Class<*>? = type

        while (current != null && current != Any::class.java) {
            for (method in current.declaredMethods) {
                if (method.isSynthetic || method.isBridge) continue

                val annotation = method.getAnnotation(PacketHandler::class.java) ?: continue

                handlers += validate(method, annotation)
            }

            current = current.superclass
        }

        return handlers
    }

    private fun validate(method: Method, annotation: PacketHandler): Handler {
        val name = "Packet handler ${method.declaringClass.name}#${method.name}"

        require(!InvokerMethods.isSuspendFunction(method)) { "$name must not be suspend" }
        require(!Modifier.isStatic(method.modifiers)) { "$name must not be static" }

        val eventType = method.parameterTypes.singleOrNull()
        require(eventType == PacketEvent::class.java || eventType == RawPacketEvent::class.java) {
            "$name must take exactly one PacketEvent parameter"
        }
        require(method.returnType == Void.TYPE) { "$name must return Unit" }

        val packetArgument = packetArgumentOf(method)

        if (eventType == PacketEvent::class.java) {
            return validateWrapper(name, method, annotation, packetArgument)
        }

        return validateRaw(name, method, annotation, packetArgument)
    }

    private fun validateWrapper(
        name: String,
        method: Method,
        annotation: PacketHandler,
        packetArgument: Type?,
    ): Handler {
        val packetType = packetArgument?.let { rawClass(it) }
        val direction = packetType?.let { wrapperDirection(it) }

        require(packetType != null && direction != null) {
            "$name must name a serverbound or clientbound packet type in its PacketEvent, " +
                "not ${describe(packetArgument)}"
        }

        return Handler(method, annotation, packetType, direction, isRaw = false)
    }

    private fun validateRaw(
        name: String,
        method: Method,
        annotation: PacketHandler,
        packetArgument: Type?,
    ): Handler {
        val packetType = packetArgument?.let { rawClass(it) }
        val directionOf = requireNotNull(rawPacketDirection) {
            "$name takes a RawPacketEvent, which only surf-api registers"
        }
        require(packetType != null && packetType != Any::class.java) {
            "$name must name a packet type in its RawPacketEvent, not ${describe(packetArgument)}"
        }

        val direction = requireNotNull(directionOf(packetType)) {
            "$name takes a RawPacketEvent for ${packetType.name}, " +
                "which is neither serverbound nor clientbound"
        }

        return Handler(method, annotation, packetType, direction, isRaw = true)
    }

    private fun wrapperDirection(packetType: Class<*>): PacketDirection? {
        return when {
            NmsServerboundPacket::class.java.isAssignableFrom(packetType) ->
                PacketDirection.SERVERBOUND

            NmsClientboundPacket::class.java.isAssignableFrom(packetType) ->
                PacketDirection.CLIENTBOUND

            else -> null
        }
    }

    private fun packetArgumentOf(method: Method): Type? {
        val eventType = method.genericParameterTypes.single() as? ParameterizedType

        return eventType?.actualTypeArguments?.single()
    }

    private fun describe(packetArgument: Type?): String? {
        val packetType = packetArgument?.let { rawClass(it) }

        return packetType?.name ?: packetArgument?.typeName
    }

    private tailrec fun rawClass(type: Type): Class<*>? {
        return when (type) {
            is Class<*> -> type
            is ParameterizedType -> type.rawType as Class<*>
            is WildcardType -> rawClass(type.upperBounds.first())
            else -> null
        }
    }

    private class Handler(
        val method: Method,
        val annotation: PacketHandler,
        val packetType: Class<*>,
        val direction: PacketDirection,
        val isRaw: Boolean,
    )

    private class Subscriptions(
        private val subscriptions: List<PacketSubscription>,
    ) : PacketSubscription {

        override fun close() {
            for (subscription in subscriptions) {
                subscription.close()
            }
        }
    }
}
