package dev.slne.surf.api.core.server.impl.event

import dev.slne.surf.api.core.server.impl.event.invoker.SurfEventInvokerFactory
import dev.slne.surf.api.event.*
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SurfEventBusImplTest {

    open class SyncEvent : SurfSyncEvent() {
        val received = mutableListOf<String>()
    }

    class SpecificSyncEvent : SyncEvent()

    open class AsyncEvent : SurfAsyncEvent() {
        val received = mutableListOf<String>()
    }

    class SpecificAsyncEvent : AsyncEvent()

    class Listener {
        @SurfEventHandler
        private fun onSync(event: SyncEvent) {
            event.received += "sync"
        }

        @SurfEventHandler
        private fun onSpecific(event: SpecificSyncEvent) {
            event.received += "specific"
        }

        @SurfEventHandler
        private fun onAsync(event: AsyncEvent) {
            event.received += "async"
        }

        @SurfEventHandler
        private fun onAsyncReturning(event: AsyncEvent): Boolean {
            return event.received.add("returning")
        }

        @SurfEventHandler
        private suspend fun onAsyncSuspending(event: AsyncEvent) {
            yield()
            event.received += "suspending"
        }
    }

    class SpecificAsyncListener {
        @SurfEventHandler
        private fun onSpecific(event: SpecificAsyncEvent) {
            event.received += "specific"
        }
    }

    class FailingListener {
        @SurfEventHandler
        fun onSync(event: SyncEvent) {
            throw IllegalStateException("handler failed for ${event.javaClass.simpleName}")
        }
    }

    private val bus = SurfEventBusImpl()

    @Test
    fun `private sync handlers receive the event and its subclasses`() {
        bus.registerListeners(Listener())

        val event = bus.callSync(SpecificSyncEvent()) as SyncEvent

        assertEquals(setOf("sync", "specific"), event.received.toSet())
    }

    @Test
    fun `sync handlers of a subclass ignore the base event`() {
        bus.registerListeners(Listener())

        val event = bus.callSync(SyncEvent()) as SyncEvent

        assertEquals(listOf("sync"), event.received)
    }

    @Test
    fun `plain value-returning and suspending async handlers complete`() = runTest {
        bus.registerListeners(Listener())

        val event = bus.callAsync(AsyncEvent()) as AsyncEvent

        assertEquals(setOf("async", "returning", "suspending"), event.received.toSet())
    }

    @Test
    fun `unregistered listeners receive nothing`() {
        val listener = Listener()
        bus.registerListeners(listener)
        bus.unregisterListeners(listener)

        val event = bus.callSync(SyncEvent()) as SyncEvent

        assertTrue(event.received.isEmpty())
    }

    @Test
    fun `unsubscribing a sync handler removes only that handler`() {
        val removed = bus.on<SyncEvent> { event -> event.received += "removed" }
        bus.on<SyncEvent> { event -> event.received += "kept" }

        removed.unsubscribe()
        val event = bus.callSync(SyncEvent()) as SyncEvent

        assertEquals(listOf("kept"), event.received)
    }

    @Test
    fun `unsubscribing an async handler removes only that handler`() = runTest {
        val removed = bus.onAsync<AsyncEvent> { event -> event.received += "removed" }
        bus.onAsync<AsyncEvent> { event -> event.received += "kept" }

        removed.unsubscribe()
        val event = bus.callAsync(AsyncEvent()) as AsyncEvent

        assertEquals(listOf("kept"), event.received)
    }

    @Test
    fun `unsubscribing a handler registered through the bus methods removes it`() = runTest {
        val sync = bus.registerHandler(SyncEvent::class.java) { event -> event.received += "sync" }
        val async = bus.registerAsyncHandler(AsyncEvent::class.java) { event ->
            event.received += "async"
        }

        sync.unsubscribe()
        async.unsubscribe()
        val syncEvent = bus.callSync(SyncEvent()) as SyncEvent
        val asyncEvent = bus.callAsync(AsyncEvent()) as AsyncEvent

        assertTrue(syncEvent.received.isEmpty())
        assertTrue(asyncEvent.received.isEmpty())
    }

    @Test
    fun `unsubscribing a handler leaves the handlers of other priorities`() {
        val high = bus.on<SyncEvent>(SurfEventPriority.HIGH) { event -> event.received += "high" }
        bus.on<SyncEvent>(SurfEventPriority.LOW) { event -> event.received += "low" }
        bus.on<SyncEvent>(SurfEventPriority.MONITOR) { event -> event.received += "monitor" }

        high.unsubscribe()
        val event = bus.callSync(SyncEvent()) as SyncEvent

        assertEquals(listOf("low", "monitor"), event.received)
    }

    @Test
    fun `unsubscribing one of two handlers of the same priority keeps the other`() {
        bus.on<SyncEvent> { event -> event.received += "first" }
        val second = bus.on<SyncEvent> { event -> event.received += "second" }
        bus.on<SyncEvent> { event -> event.received += "third" }

        second.unsubscribe()
        val event = bus.callSync(SyncEvent()) as SyncEvent

        assertEquals(listOf("first", "third"), event.received)
    }

    @Test
    fun `unsubscribing a handler of a base type stops it for subclass events`() {
        val subscription = bus.on<SyncEvent> { event -> event.received += "base" }
        val before = bus.callSync(SpecificSyncEvent()) as SyncEvent

        subscription.unsubscribe()
        val after = bus.callSync(SpecificSyncEvent()) as SyncEvent

        assertEquals(listOf("base"), before.received)
        assertTrue(after.received.isEmpty())
    }

    @Test
    fun `unsubscribing twice is harmless and removes nothing else`() = runTest {
        val sync = bus.on<SyncEvent> { event -> event.received += "removed" }
        val async = bus.onAsync<AsyncEvent> { event -> event.received += "removed" }
        bus.on<SyncEvent> { event -> event.received += "kept" }
        bus.onAsync<AsyncEvent> { event -> event.received += "kept" }

        sync.unsubscribe()
        sync.unsubscribe()
        sync.close()
        async.unsubscribe()
        async.unsubscribe()
        val syncEvent = bus.callSync(SyncEvent()) as SyncEvent
        val asyncEvent = bus.callAsync(AsyncEvent()) as AsyncEvent

        assertEquals(listOf("kept"), syncEvent.received)
        assertEquals(listOf("kept"), asyncEvent.received)
    }

    @Test
    fun `closing a subscription removes the handler`() {
        val subscription = bus.on<SyncEvent> { event -> event.received += "closed" }

        subscription.close()
        val event = bus.callSync(SyncEvent()) as SyncEvent

        assertTrue(event.received.isEmpty())
    }

    @Test
    fun `unsubscribing a handler keeps the annotated listeners`() {
        bus.registerListeners(Listener())
        val subscription = bus.on<SyncEvent> { event -> event.received += "lambda" }

        subscription.unsubscribe()
        val event = bus.callSync(SyncEvent()) as SyncEvent

        assertEquals(listOf("sync"), event.received)
    }

    @Test
    fun `unregistering a listener keeps the lambda handlers`() {
        val listener = Listener()
        bus.registerListeners(listener)
        bus.on<SyncEvent> { event -> event.received += "lambda" }

        bus.unregisterListeners(listener)
        val event = bus.callSync(SyncEvent()) as SyncEvent

        assertEquals(listOf("lambda"), event.received)
    }

    @Test
    fun `unregistering a subscription as a listener removes nothing`() {
        val subscription = bus.on<SyncEvent> { event -> event.received += "lambda" }

        bus.unregisterListeners(subscription)
        val event = bus.callSync(SyncEvent()) as SyncEvent

        assertEquals(listOf("lambda"), event.received)
    }

    @Test
    fun `sync invokers skip events of another type`() {
        val eventType = SpecificSyncEvent::class.java
        val method = Listener::class.java.getDeclaredMethod("onSpecific", eventType)
        val invoker = SurfEventInvokerFactory.createSync(Listener(), method, eventType)
        val event = SyncEvent()

        invoker.invoke(event)

        assertTrue(event.received.isEmpty())
    }

    @Test
    fun `async invokers skip events of another type`() = runTest {
        val eventType = SpecificAsyncEvent::class.java
        val method = SpecificAsyncListener::class.java.getDeclaredMethod("onSpecific", eventType)
        val invoker = SurfEventInvokerFactory.createAsync(
            SpecificAsyncListener(),
            method,
            eventType,
        )
        val event = AsyncEvent()

        invoker.invoke(event)

        assertTrue(event.received.isEmpty())
    }

    @Test
    fun `invokers rethrow the handler's exception`() {
        val eventType = SyncEvent::class.java
        val method = FailingListener::class.java.getDeclaredMethod("onSync", eventType)
        val invoker = SurfEventInvokerFactory.createSync(FailingListener(), method, eventType)

        val failure = assertFailsWith<IllegalStateException> { invoker.invoke(SyncEvent()) }

        assertEquals("handler failed for SyncEvent", failure.message)
    }
}
