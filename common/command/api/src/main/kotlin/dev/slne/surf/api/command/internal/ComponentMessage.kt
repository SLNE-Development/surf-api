package dev.slne.surf.api.command.internal

import com.mojang.brigadier.Message
import dev.slne.surf.api.messages.adventure.plain
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike

/**
 * Brigadier message that carries a component, for a platform to convert into its own message.
 *
 * [getString] returns the plain text of the component.
 */
@InternalSurfApi
class ComponentMessage(private val component: Component) : Message, ComponentLike {
    override fun asComponent(): Component = component

    override fun getString(): String = component.plain()
}
