package dev.slne.surf.nats.client

import dev.slne.surf.nats.InternalNatsApi
import dev.slne.surf.nats.NatsClient
import dev.slne.surf.nats.NatsRegistration
import dev.slne.surf.nats.bytecode.ListenerInvoker
import dev.slne.surf.nats.bytecode.ListenerInvokerFactory
import dev.slne.surf.nats.bytecode.ServiceProxyFactory
import dev.slne.surf.nats.codec.NatsCodec
import dev.slne.surf.nats.codec.NatsHeaders
import dev.slne.surf.nats.config.natsConfig
import dev.slne.surf.nats.connection.NatsConnectionManager
import dev.slne.surf.nats.connection.SharedNatsConnection
import dev.slne.surf.nats.descriptor.NatsEvent
import dev.slne.surf.nats.embedded.NatsClientControl
import dev.slne.surf.nats.event.*
import dev.slne.surf.nats.protocol.ProtocolHeaders
import dev.slne.surf.nats.rpc.*
import dev.slne.surf.nats.runtime.AbstractNatsClient
import dev.slne.surf.nats.runtime.randomId
import io.nats.client.Dispatcher
import kotlinx.coroutines.*
import org.jetbrains.annotations.Blocking
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.reflect.KClass
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/**
 * JVM implementation of `NatsClient` on the shared connection of [NatsConnectionManager].
 *
 * Listeners and service handlers run in [clientScope] on [Dispatchers.Default], so they must not
 * block. An exception that escapes a coroutine of the scope is logged. [close] cancels the scope.
 *
 * A client holds a share of the connection from [connect] until it closes. Only a connected client
 * publishes, registers, creates eager service proxies and sends the calls of a proxy: a client that
 * no context connected rejects these, whatever other clients hold the connection. A lazy proxy
 * needs no connection to be created, only to be called.
 */
@InternalNatsApi
internal class NatsClientImpl(
    name: String,
    private val onClose: (NatsClientImpl) -> Unit,
) : AbstractNatsClient<NatsRegistration>(name), NatsClient, NatsClientControl {

    internal val clientScope = CoroutineScope(
        Dispatchers.Default +
            CoroutineName("surf-nats/$name") +
            SupervisorJob() +
            CoroutineExceptionHandler { context, throwable ->
                val coroutine = context[CoroutineName]?.name ?: "surf-nats/$name"
                logger.error("Unhandled exception in coroutine '$coroutine'", throwable)
            },
    )

    private val serviceProxies = ConcurrentHashMap<Class<*>, Any>()

    private val services = ConcurrentHashMap<String, ServiceRegistration>()

    internal val eventSubscriptions = EventSubscriptions(this)

    private val replyDispatcherLock = Any()

    private val registrationsInProgress = RegistrationsInProgress(lifecycle::requireAccepting)

    private val inboundDrainStarted = AtomicBoolean(false)

    private val inboundDrained = CompletableFuture<Unit>()

    private val connectionLock = Any()

    private var holdsConnection = false

    private var connectionReleased = false

    /**
     * Set once by [connect] and never cleared, so a call racing [close] reports the closed client
     * instead of a missing connection. Volatile: [connect] runs on the context's thread, the calls
     * come from any other.
     */
    @Volatile
    private var hasConnected = false

    @Volatile
    private var replyDispatcher: Dispatcher? = null

    val origin = NatsHeaders.origin(name)

    internal fun headers() = NatsHeaders.forOrigin(origin)

    override fun publish(event: NatsEvent) {
        requireConnected()
        val descriptor = eventDescriptor(event.javaClass)
        val data = NatsCodec.encode(descriptor.serializer, event)
        val header = headers().add(ProtocolHeaders.EVENT_ID, randomId())
        val connection = NatsConnectionManager.connection()

        requireEventFits(
            descriptor.type.name,
            descriptor.subject,
            data.size + header.serializedLength(),
            connection.serverInfo.maxPayload,
        )

        connection.publish(descriptor.subject, header, data)
    }

    override suspend fun registerListener(listener: Any): NatsRegistration {
        return registerListener(listener, listener.javaClass)
    }

    override suspend fun registerListener(listener: Any, scanType: Class<*>): NatsRegistration {
        requireConnected()

        return trackRegistration {
            val methods = ListenerMethods.findListenerMethods(listener, this, scanType)
            val entries = methods.map { it to ListenerInvokerFactory.create(listener, it.method) }

            val added = ArrayList<Pair<ListenerMethod, ListenerInvoker>>()

            try {
                for (entry in entries) {
                    eventSubscriptions.add(entry.first, entry.second)
                    added += entry
                }

                flush()
            } catch (e: Throwable) {
                for ((method, invoker) in added) {
                    try {
                        eventSubscriptions.remove(method, invoker)
                    } catch (cleanup: Exception) {
                        e.addSuppressed(cleanup)
                    }
                }

                throw e
            }

            EventListenerRegistration(this, entries).also { registerRegistration(it) }
        }
    }

    override suspend fun <S : Any> registerService(
        type: KClass<S>,
        implementation: S,
    ): NatsRegistration {
        return register(type, implementation, interceptor = null)
    }

    override suspend fun <S : Any> registerService(
        type: KClass<S>,
        implementation: S,
        interceptor: NatsPersistentInterceptor,
    ): NatsRegistration = register(type, implementation, interceptor)

    private suspend fun <S : Any> register(
        type: KClass<S>,
        implementation: S,
        interceptor: NatsPersistentInterceptor?,
    ): NatsRegistration {
        requireConnected()

        return trackRegistration {
            require(type.java.isInstance(implementation)) {
                "${implementation.javaClass.name} does not implement ${type.java.name}"
            }
            val descriptor = serviceDescriptor(type.java)
            services[descriptor.name]?.let { existing ->
                error(alreadyRegistered(descriptor, existing))
            }

            val registration = ServiceRegistration(this, descriptor, implementation, interceptor)
            services.putIfAbsent(descriptor.name, registration)?.let { existing ->
                registration.discard()
                error(alreadyRegistered(descriptor, existing))
            }

            try {
                registration.subscribe()
            } catch (e: Throwable) {
                registration.close()
                throw e
            }

            registerRegistration(registration)
            registration
        }
    }

    /**
     * Rejects the call of a client that no context connected.
     *
     * A closed client reports that it is closed instead.
     */
    internal fun requireConnected() {
        checkOpen()
        check(hasConnected) {
            "${lifecycle.label} is not connected. Inject the context's NatsClient or declare this " +
                "client as a @Bean, and call it from SurfLifecycle.onLoad or later; constructor " +
                "and @PostConstruct calls run before the context connects."
        }
    }

    private inline fun <T> trackRegistration(register: () -> T): T {
        registrationsInProgress.enter()

        try {
            return register()
        } finally {
            registrationsInProgress.exit()
        }
    }

    private fun alreadyRegistered(
        descriptor: ServiceDescriptor,
        existing: ServiceRegistration,
    ): String {
        val type = descriptor.type.name
        val existingType = existing.descriptor.type.name

        return if (existingType == type) {
            "$type is already registered on NatsClient[$name]"
        } else {
            "Service ${descriptor.name} of $type is already registered on " +
                "NatsClient[$name] by $existingType"
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun <S : Any> service(type: KClass<S>): S {
        requireConnected()

        return (serviceProxies[type.java] ?: createProxy(type.java, lazy = false)) as S
    }

    @Suppress("UNCHECKED_CAST")
    override fun <S : Any> lazyService(type: KClass<S>): S {
        checkOpen()

        return (serviceProxies[type.java] ?: createProxy(type.java, lazy = true)) as S
    }

    /**
     * Creates the proxy of [type]. An eager proxy starts its caller right away, which needs the
     * connection; a lazy one starts it with its first call.
     */
    private fun createProxy(type: Class<*>, lazy: Boolean): Any {
        lifecycle.requireCloseNotStarted()
        var proxy: Any? = null
        lifecycle.admitBeforeClose(
            add = {
                proxy = serviceProxies.computeIfAbsent(type) { serviceType ->
                    val descriptor = serviceDescriptor(serviceType)

                    if (lazy) {
                        ServiceProxyFactory.create(descriptor, LazyRpcCaller(this, descriptor))
                    } else {
                        val caller = RpcCallerImpl(this, descriptor)
                        ServiceProxyFactory.create<Any>(descriptor, caller).also { caller.start() }
                    }
                }
            },
            undo = { proxy?.let { serviceProxies.remove(type, it) } },
        )

        return checkNotNull(proxy)
    }

    override fun closeRegistration(registration: NatsRegistration): Unit = registration.close()

    internal fun unregisterService(registration: ServiceRegistration) {
        services.remove(registration.descriptor.name, registration)
    }

    internal fun eventDescriptor(type: Class<*>): EventDescriptor {
        return EVENT_DESCRIPTORS.get(type)
    }

    internal fun serviceDescriptor(type: Class<*>): ServiceDescriptor {
        return SERVICE_DESCRIPTORS.get(type)
    }

    internal fun replyDispatcher(): Dispatcher {
        replyDispatcher?.let { return it }

        synchronized(replyDispatcherLock) {
            requireConnected()
            return replyDispatcher
                ?: NatsConnectionManager.connection().createDispatcher()
                    .also { replyDispatcher = it }
        }
    }

    /**
     * Stops inbound work: rejects new registrations, waits for the registrations in progress,
     * closes the service registrations, drains the listener subscriptions and closes the remaining
     * registrations. Returns once the handlers that were running have finished or were cancelled
     * after the drain timeout.
     *
     * Services stop taking requests first, so a long drain does not extend their request window.
     * The listener registrations stay open until the drain ends, so the events the client already
     * received still reach their listeners. When the drain returns, no listener receives another
     * event.
     *
     * Publishing, service calls and new service proxies keep working until [close]. The reply and
     * presence subscriptions of service proxies stay active as well. The steps run in turn, each
     * bounded by `drainTimeout` except a dispatcher drain, which can take twice that (flush, then
     * wait). The whole call takes at most `(2 × services + 3) × drainTimeout`: one for
     * registrations in progress, two per service registration and two for listener handlers.
     *
     * Later and concurrent calls, including [close], wait until the first drain finishes. A handler
     * of this client that calls [close] during the drain blocks until the drain gives up on that
     * handler at its drain timeout.
     */
    @Blocking
    override fun stopAccepting() {
        lifecycle.stopAccepting()
        drainInboundOnce {
            val timeout = natsConfig.drainTimeout.seconds
            awaitRegistrationsInProgress(timeout)
            closeRegistrations { it is ServiceRegistration }
            eventSubscriptions.drain(timeout)
            closeRegistrations()
        }
    }

    /**
     * Closes the registrations, then the client.
     *
     * Without a prior [stopAccepting], running listener handlers are cancelled instead of awaited.
     * A concurrent [stopAccepting] that already started its drain is awaited first.
     */
    override fun close() {
        if (!lifecycle.beginClose()) return
        // Running handlers may still publish and call through this client while their registrations
        // drain
        drainInboundOnce { closeRegistrations() }
        lifecycle.markClosed()
        closeReplyDispatcher()
        serviceProxies.clear()
        eventSubscriptions.close()
        clientScope.cancel("${lifecycle.label} closed")
        releaseConnection()
        onClose(this)
    }

    @Blocking
    override fun connect() {
        synchronized(connectionLock) {
            check(!connectionReleased) { "NatsClient[$name] is closed" }
            if (holdsConnection) return

            SharedNatsConnection.acquire()
            holdsConnection = true
            hasConnected = true
        }
    }

    /**
     * Returns this client's share of the connection, if it holds one, and keeps [connect] from
     * taking another.
     */
    @Blocking
    private fun releaseConnection() {
        synchronized(connectionLock) {
            connectionReleased = true
            if (!holdsConnection) return

            holdsConnection = false
            SharedNatsConnection.release()
        }
    }

    @Blocking
    private inline fun drainInboundOnce(drain: () -> Unit) {
        if (!inboundDrainStarted.compareAndSet(false, true)) {
            inboundDrained.join()

            return
        }

        try {
            drain()
        } finally {
            inboundDrained.complete(Unit)
        }
    }

    private fun awaitRegistrationsInProgress(timeout: Duration) {
        if (!registrationsInProgress.awaitNone(timeout)) {
            logger.warn(
                "Registrations still in progress after $timeout are rolled back once they finish subscribing",
            )
        }
    }

    private fun closeReplyDispatcher() {
        synchronized(replyDispatcherLock) {
            replyDispatcher?.let { closeDispatcher(it, "reply dispatcher") }
            replyDispatcher = null
        }
    }

    /**
     * Drains [dispatcher], waiting up to [timeout] for the messages it already received. Closes it
     * when the drain fails or times out.
     *
     * Waiting for the flush lock and starting the drain share [timeout], and waiting for the drain
     * to complete gets another [timeout], so the call can take twice as long.
     */
    internal fun drainDispatcher(dispatcher: Dispatcher, timeout: Duration, what: String) {
        val drained = try {
            NatsConnectionManager.withFlushLock(timeout.toJavaDuration()) { dispatcher.drain(it) }
                .get(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (e: Exception) {
            logger.warn("Failed to drain $what", e)
            false
        }

        if (!drained) {
            closeDispatcher(dispatcher, what)
        }
    }

    internal fun closeDispatcher(dispatcher: Dispatcher, what: String) {
        try {
            NatsConnectionManager.connection().closeDispatcher(dispatcher)
        } catch (e: Exception) {
            logger.warn("Failed to close $what", e)
        }
    }

    /**
     * Waits until the server has processed everything sent so far, at most 5 seconds. Throws a
     * [java.util.concurrent.TimeoutException] when the time runs out.
     */
    internal suspend fun flush() {
        NatsConnectionManager.flush(5.seconds.toJavaDuration())
    }

    private companion object {
        private val EVENT_DESCRIPTORS = object : ClassValue<EventDescriptor>() {
            override fun computeValue(type: Class<*>): EventDescriptor = EventDescriptor.of(type)
        }

        private val SERVICE_DESCRIPTORS = object : ClassValue<ServiceDescriptor>() {
            override fun computeValue(type: Class<*>): ServiceDescriptor {
                return ServiceDescriptor.of(type)
            }
        }
    }
}
