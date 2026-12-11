package dev.slne.surf.api.paper.server.impl.permission

import dev.slne.surf.api.core.permission.PermissionDefault
import dev.slne.surf.api.core.permission.PermissionRegistrar
import dev.slne.surf.api.core.permission.PermissionRegistry
import dev.slne.surf.api.spring.SurfContexts
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.bukkit.Bukkit
import org.bukkit.permissions.Permission
import org.bukkit.plugin.PluginManager
import org.springframework.beans.factory.getBean
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Fallback
import kotlin.test.*
import org.bukkit.permissions.PermissionDefault as BukkitPermissionDefault

class PaperPermissionRegistrarTest {

    private val registered = HashMap<String, Permission>()
    private val registry = object : PermissionRegistry() {}
    private val root = AnnotationConfigApplicationContext()

    @BeforeTest
    fun installServerAndRoot() {
        val pluginManager = mockk<PluginManager>()
        every { pluginManager.getPermission(any()) } answers { registered[firstArg()] }
        every { pluginManager.addPermission(any()) } answers {
            val permission = firstArg<Permission>()
            require(registered.put(permission.name, permission) == null) {
                "The permission ${permission.name} is already defined!"
            }
        }

        mockkStatic(Bukkit::class)
        every { Bukkit.getPluginManager() } returns pluginManager

        SurfContexts.uninstall()
        root.register(FallbackRegistrar::class.java, PaperPermissionRegistrar::class.java)
        root.refresh()
        SurfContexts.install(root)
    }

    @AfterTest
    fun uninstallServerAndRoot() {
        SurfContexts.uninstall()
        root.close()
        unmockkStatic(Bukkit::class)
    }

    @Test
    fun `the Paper registrar takes precedence over the no-op fallback`() {
        assertIs<PaperPermissionRegistrar>(root.getBean<PermissionRegistrar>())
    }

    @Test
    fun `creating the same node twice returns it both times`() {
        assertEquals("lobby.build", registry.create("lobby.build"))
        assertEquals("lobby.build", registry.create("lobby.build"))
        assertEquals(setOf("lobby.build"), registered.keys)
    }

    @Test
    fun `the default and the description reach the Bukkit permission`() {
        registry.create("lobby.fly", PermissionDefault.NOT_OP, description = "Allows flying")

        val permission = assertNotNull(registered["lobby.fly"])
        assertEquals(BukkitPermissionDefault.NOT_OP, permission.default)
        assertEquals("Allows flying", permission.description)
    }

    @Test
    fun `a node defaults to operators`() {
        registry.create("lobby.build")

        assertEquals(BukkitPermissionDefault.OP, registered.getValue("lobby.build").default)
    }

    @Test
    fun `the first registration of a node decides its default`() {
        registry.create("lobby.fly", PermissionDefault.TRUE)
        registry.create("lobby.fly", PermissionDefault.FALSE)

        assertEquals(BukkitPermissionDefault.TRUE, registered.getValue("lobby.fly").default)
    }

    @Test
    fun `a node registered elsewhere is neither replaced nor an error`() {
        val existing = Permission("lobby.build", BukkitPermissionDefault.FALSE)
        registered[existing.name] = existing

        assertEquals("lobby.build", registry.create("lobby.build"))
        assertSame(existing, registered["lobby.build"])
    }

    @Fallback
    private class FallbackRegistrar : PermissionRegistrar {

        override fun register(node: String, default: PermissionDefault, description: String?) {}
    }
}
