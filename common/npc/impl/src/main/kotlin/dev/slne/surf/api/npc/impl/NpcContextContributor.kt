package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.context.ContextContributor
import dev.slne.surf.api.spring.context.PluginDescriptor
import org.springframework.beans.factory.getBean
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.stereotype.Component

/**
 * Registers in every plugin context the NPCs of that plugin, a [dev.slne.surf.api.npc.SurfNpcs]
 * bean.
 *
 * The bean is primary, so a plugin injects its own NPCs also where an ancestor context holds such a
 * bean. The NPCs are deleted when the context closes, so a plugin whose enable failed leaves none
 * in the world.
 */
@InternalSurfApi
@Component
class NpcContextContributor : ContextContributor {

    override fun contribute(context: AnnotationConfigApplicationContext, plugin: PluginDescriptor) {
        val npcs = RootBeanDefinition(OwnedNpcs::class.java).apply {
            setInstanceSupplier { OwnedNpcs(owner = plugin.name, bodies = context.getBean()) }
            isPrimary = true
            destroyMethodName = OwnedNpcs::deleteAll.name
        }

        context.registerBeanDefinition("surfNpcs", npcs)
    }
}
