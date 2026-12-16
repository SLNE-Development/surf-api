package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.common.invoker.InvokerFactory
import dev.slne.surf.api.common.invoker.InvokerMethods
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.lang.invoke.MethodHandles
import java.lang.reflect.Method

/**
 * Calls a `@PacketHandler` method with the event of the packet it handles.
 */
@InternalSurfApi
fun interface PacketEventInvoker {

    /**
     * Calls the handler method.
     *
     * @param event a `PacketEvent` or a `RawPacketEvent`, matching the handler's parameter
     */
    fun invoke(event: Any)
}

/**
 * Creates the hidden-class invokers of `@PacketHandler` methods.
 */
@InternalSurfApi
object PacketHandlerInvokerFactory {
    private val lookup: MethodHandles.Lookup = MethodHandles.lookup()
    private val factory = InvokerFactory(PacketEventInvoker::class.java, lookup)

    /**
     * Creates an invoker of [method] on [target].
     *
     * A non-public [method] or a non-public declaring class is allowed.
     *
     * @param target the bean declaring [method]
     * @param method a non-static method with one parameter and no result
     * @throws IllegalAccessException if [method] is not accessible
     */
    fun create(target: Any, method: Method): PacketEventInvoker {
        return factory.create(InvokerMethods.bind(method, target, lookup))
    }
}
