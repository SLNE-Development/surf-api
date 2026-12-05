package dev.slne.surf.api.core.server.impl.messages.pagination.suspend

import dev.slne.surf.api.core.server.impl.messages.pagination.InternalPaginationBridgeImpl
import dev.slne.surf.api.messages.pagination.SuspendPagination
import dev.slne.surf.api.messages.pagination.SuspendPaginationBuilder
import dev.slne.surf.api.messages.pagination.SuspendPaginationClickEventProvider
import dev.slne.surf.api.messages.pagination.SuspendPaginationRowRenderer
import dev.slne.surf.api.spring.context.COROUTINE_SCOPE_BEAN
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import org.springframework.beans.factory.config.BeanDefinitionCustomizer
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Supplier
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SuspendPaginationClickScopeTest {

    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun cancelScopes() {
        runBlocking {
            runtimeScope.coroutineContext.job.cancelAndJoin()
            pluginScope.coroutineContext.job.cancelAndJoin()
        }
    }

    private fun builder(): SuspendPaginationBuilder<Int> {
        val bridge = InternalPaginationBridgeImpl(runtimeScope)

        return bridge.createPaginationBuilderSuspend<Int>().apply {
            title = Component.text("Test")
            resultsPerPage = 1
            rowRenderer = object : SuspendPaginationRowRenderer<Int> {
                override suspend fun CoroutineScope.renderRow(
                    value: Int,
                    index: Int,
                ): Collection<Component> {
                    return listOf(Component.text("row $value"))
                }
            }
        }
    }

    private suspend fun SuspendPaginationBuilder<Int>.receiversOfRender(): List<CoroutineScope> {
        val receivers = CopyOnWriteArrayList<CoroutineScope>()
        clickEventProvider = object : SuspendPaginationClickEventProvider<Int> {
            override suspend fun CoroutineScope.getCallback(
                targetPage: Int,
                pagination: SuspendPagination<Int>,
                content: Collection<Int>,
            ): ClickEvent<*> {
                receivers.add(this)

                return ClickEvent.runCommand("/page $targetPage")
            }
        }

        build().render(listOf(1, 2, 3), 2)

        return receivers.toList()
    }

    @Test
    fun `click scope defaults to the runtime scope`() {
        assertSame(runtimeScope, builder().clickScope)
    }

    @Test
    fun `click event provider receives the runtime scope when no click scope is set`() = runTest {
        val receivers = builder().receiversOfRender()

        assertTrue(receivers.isNotEmpty(), "the footer has to ask the provider for a callback")
        for (receiver in receivers) {
            assertSame(runtimeScope, receiver)
        }
    }

    @Test
    fun `click event provider receives the click scope that was set`() = runTest {
        val receivers = builder().apply { clickScope = pluginScope }.receiversOfRender()

        assertTrue(receivers.isNotEmpty(), "the footer has to ask the provider for a callback")
        for (receiver in receivers) {
            assertSame(pluginScope, receiver)
        }
    }

    @Test
    fun `bridge bean takes the scope named as the root coroutine scope`() {
        val otherScope = CoroutineScope(Job())
        val context = AnnotationConfigApplicationContext()

        try {
            context.registerBean(
                COROUTINE_SCOPE_BEAN,
                CoroutineScope::class.java,
                Supplier { runtimeScope },
            )
            context.registerBean(
                "hostedApplicationScope",
                CoroutineScope::class.java,
                Supplier { otherScope },
                BeanDefinitionCustomizer { definition -> definition.isPrimary = true },
            )
            context.register(InternalPaginationBridgeImpl::class.java)
            context.refresh()

            val bridge = context.getBean(InternalPaginationBridgeImpl::class.java)

            assertSame(runtimeScope, bridge.createPaginationBuilderSuspend<Int>().clickScope)
        } finally {
            context.close()
            otherScope.cancel()
        }
    }
}
