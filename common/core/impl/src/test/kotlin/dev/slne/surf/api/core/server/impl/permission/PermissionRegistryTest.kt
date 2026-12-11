package dev.slne.surf.api.core.server.impl.permission

import dev.slne.surf.api.core.permission.PermissionDefault
import dev.slne.surf.api.core.permission.PermissionRegistrar
import dev.slne.surf.api.core.permission.PermissionRegistry
import dev.slne.surf.api.spring.SurfContexts
import org.springframework.beans.factory.getBean
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.test.*

class PermissionRegistryTest {

    private val registry = object : PermissionRegistry() {}
    private val recorder = RecordingRegistrar()
    private val root = AnnotationConfigApplicationContext()

    @BeforeTest
    fun uninstallLeftoverRoot() {
        SurfContexts.uninstall()
    }

    @AfterTest
    fun uninstallRoot() {
        SurfContexts.uninstall()
        root.close()
    }

    @Test
    fun `the no-op registrar creates the same node twice without failing`() {
        installRoot(NoOpPermissionRegistrar())

        assertEquals("lobby.build", registry.create("lobby.build"))
        assertEquals("lobby.build", registry.create("lobby.build"))
    }

    @Test
    fun `the no-op registrar serves a root without another registrar`() {
        root.register(NoOpPermissionRegistrar::class.java)
        root.refresh()

        assertIs<NoOpPermissionRegistrar>(root.getBean<PermissionRegistrar>())
    }

    @Test
    fun `another registrar takes precedence over the no-op fallback`() {
        root.register(NoOpPermissionRegistrar::class.java)
        root.beanFactory.registerSingleton("recorder", recorder)
        root.refresh()

        assertSame(recorder, root.getBean<PermissionRegistrar>())
    }

    @Test
    fun `create hands the node, default and description to the registrar`() {
        installRoot(recorder)

        registry.create("lobby.fly", PermissionDefault.TRUE, description = "Allows flying")

        val expected = Registration(
            "lobby.fly",
            PermissionDefault.TRUE,
            description = "Allows flying",
        )
        assertEquals(listOf(expected), recorder.registrations)
    }

    @Test
    fun `create defaults to operators and no description`() {
        installRoot(recorder)

        registry.create("lobby.build")

        val expected = Registration("lobby.build", PermissionDefault.OP, description = null)
        assertEquals(listOf(expected), recorder.registrations)
    }

    @Test
    fun `create fails with a clear message before the runtime has loaded`() {
        val failure = assertFailsWith<IllegalStateException> { registry.create("lobby.build") }

        assertTrue("before surf-api's runtime loaded" in failure.message.orEmpty())
        assertTrue(recorder.registrations.isEmpty())
    }

    private fun installRoot(registrar: PermissionRegistrar) {
        root.beanFactory.registerSingleton("registrar", registrar)
        root.refresh()
        SurfContexts.install(root)
    }

    private data class Registration(
        val node: String,
        val default: PermissionDefault,
        val description: String?,
    )

    private class RecordingRegistrar : PermissionRegistrar {

        val registrations = ArrayList<Registration>()

        override fun register(node: String, default: PermissionDefault, description: String?) {
            registrations.add(Registration(node, default, description))
        }
    }
}
