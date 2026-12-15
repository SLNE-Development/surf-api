package dev.slne.minestom.example.plugin

import dev.slne.surf.api.event.SurfEventHandler
import dev.slne.surf.api.minestom.chat.AsyncPlayerChatEvent
import dev.slne.surf.api.minestom.chat.ChatRenderer
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.springframework.stereotype.Service

/**
 * Prefixes every chat message. surf-api registers the bean's `@SurfEventHandler` methods when the
 * plugin is enabled and unregisters them when it is disabled.
 */
@Service
class ExampleChat {

    /**
     * Runs off the tick thread, so the renderer may suspend or block.
     */
    @SurfEventHandler
    fun onChat(event: AsyncPlayerChatEvent) {
        event.renderer = ChatRenderer.viewerUnaware { _, name, message ->
            Component.text()
                .append(Component.text("[Example] ", NamedTextColor.AQUA))
                .append(name)
                .append(Component.text(": ", NamedTextColor.GRAY))
                .append(message)
                .build()
        }
    }
}
