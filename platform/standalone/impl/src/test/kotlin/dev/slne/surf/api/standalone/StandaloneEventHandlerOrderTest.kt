package dev.slne.surf.api.standalone

import dev.slne.standalone.disableorder.DisableOrder
import dev.slne.standalone.disableorder.DisableOrderEvent
import kotlinx.coroutines.test.runTest
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/**
 * Checks that the standalone runtime unregisters the root context's event handler beans before it
 * runs the disable hooks.
 */
class StandaloneEventHandlerOrderTest {

    private val dataDirectory = createTempDirectory("surf-standalone-disable-order")

    @BeforeTest
    fun resetFixture() {
        DisableOrder.reset()
    }

    @AfterTest
    fun shutDown() = runTest {
        SurfApiStandaloneBootstrap.shutdown()
        dataDirectory.toFile().deleteRecursively()
    }

    @Test
    fun `an event fired by a disable hook reaches no event handler bean`() = runTest {
        SurfApiStandaloneBootstrap.bootstrap(application())
        SurfApiStandaloneBootstrap.enable(registerShutdownHook = false)

        SurfApiStandaloneBootstrap.shutdown()

        assertEquals(listOf("enable", "disable"), DisableOrder.hooks)
        assertEquals(listOf("enable"), DisableOrder.handled)
    }

    @Test
    fun `an adopted context's disable hook reaches no event handler bean`() {
        val context = AnnotationConfigApplicationContext()
        SurfApiStandaloneBootstrap.adopt(context, application())
        context.scan(PACKAGE)
        context.refresh()

        context.close()

        assertEquals(listOf("enable", "disable"), DisableOrder.hooks)
        assertEquals(listOf("enable"), DisableOrder.handled)
    }

    @Test
    fun `a failed enable unregisters the event handler beans before the shutdown`() = runTest {
        DisableOrder.failEnable = true
        SurfApiStandaloneBootstrap.bootstrap(application())

        assertFails { SurfApiStandaloneBootstrap.enable(registerShutdownHook = false) }
        DisableOrderEvent("after the failed enable").call()
        SurfApiStandaloneBootstrap.shutdown()

        assertEquals(listOf("enable", "disable"), DisableOrder.hooks)
        assertEquals(listOf("enable"), DisableOrder.handled)
    }

    private fun application(): StandaloneApplication {
        return StandaloneApplication(
            name = "disable-order",
            basePackages = listOf(PACKAGE),
            classLoader = javaClass.classLoader,
            dataDirectory = dataDirectory,
        )
    }

    private companion object {
        const val PACKAGE = "dev.slne.standalone.disableorder"
    }
}
