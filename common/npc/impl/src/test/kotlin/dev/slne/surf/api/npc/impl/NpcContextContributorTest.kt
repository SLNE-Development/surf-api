package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.event.SurfEventBus
import dev.slne.surf.api.npc.Npc
import dev.slne.surf.api.npc.SurfNpcs
import dev.slne.surf.api.npc.impl.body.NpcBodies
import dev.slne.surf.api.spring.SurfLifecycle
import dev.slne.surf.api.spring.context.ContextContributor
import dev.slne.surf.api.spring.context.PluginContext
import dev.slne.surf.api.spring.context.PluginDescriptor
import dev.slne.surf.api.spring.context.SurfContextManager
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.springframework.beans.factory.getBean
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.support.registerBean
import java.util.*
import kotlin.test.*

class NpcContextContributorTest {

    private val root = AnnotationConfigApplicationContext().apply {
        beanFactory.registerSingleton("npcPlatform", FakeNpcPlatform())
        beanFactory.registerSingleton("surfEventBus", mockk<SurfEventBus>())
        scan("dev.slne.surf.api.npc.impl")
        refresh()
    }
    private val serverNpcs = OwnedNpcs(owner = "server", bodies = root.getBean<NpcBodies>())
    private val manager = SurfContextManager(root) { false }

    @BeforeTest
    fun registerServerNpcs() {
        root.beanFactory.registerSingleton("serverNpcs", serverNpcs)
    }

    @AfterTest
    fun closeContexts() {
        manager.closeAll()
        root.close()
    }

    @Test
    fun `two plugins may use one npc name and each injects its own bean`() {
        val shop = start("shop") { registerBean<NpcUser>() }.context.getBean<NpcUser>()
        val quest = start("quest") { registerBean<NpcUser>() }.context.getBean<NpcUser>()

        val keeper = shop.pluginNpcs.globalNpc(name = "keeper", location = SPAWN)
        val other = quest.pluginNpcs.globalNpc(name = "keeper", location = SPAWN)

        assertSame(keeper, shop.pluginNpcs["keeper"])
        assertSame(other, quest.pluginNpcs["keeper"])
        assertNull(serverNpcs["keeper"])
    }

    @Test
    fun `npcs of a plugin whose enable failed are gone once its context closes`() = runTest {
        val context = start("shop") { registerBean<FailingEnable>() }
        context.load()
        assertFails { context.enable() }
        val failed = context.context.getBean<FailingEnable>()
        val keeper = assertNotNull(failed.keeper)

        manager.close("shop")

        assertTrue(keeper.isDeleted)
    }

    @Test
    fun `the contributor is listed for hosts that find it by service loader`() {
        val contributors = ServiceLoader.load(ContextContributor::class.java)

        assertTrue(contributors.any { it is NpcContextContributor })
    }

    private fun start(
        name: String,
        beans: AnnotationConfigApplicationContext.() -> Unit,
    ): PluginContext {
        val descriptor = PluginDescriptor(
            name = name,
            classLoader = javaClass.classLoader,
            source = null,
            basePackages = listOf("dev.slne.surf.npcfixture"),
        )

        return manager.start(descriptor, CoroutineScope(SupervisorJob()), beans)
    }

    private class NpcUser(val pluginNpcs: SurfNpcs)

    private class FailingEnable(private val npcs: SurfNpcs) : SurfLifecycle {
        var keeper: Npc? = null

        override suspend fun onEnable() {
            keeper = npcs.globalNpc(name = "keeper", location = SPAWN)
            error("The enable fails.")
        }
    }
}
