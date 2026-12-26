package dev.slne.surf.api.paper.server.placeholder.fixture.registration

import dev.slne.surf.api.paper.placeholder.Placeholder
import dev.slne.surf.api.paper.placeholder.PlaceholderExpansion
import dev.slne.surf.api.spring.SpringComponent
import net.kyori.adventure.text.Component
import org.bukkit.OfflinePlayer
import org.springframework.beans.factory.DisposableBean
import java.util.*

@PlaceholderExpansion(
    "registered",
    placeholders = [BeanPlaceholders::class, PlainPlaceholders::class, ObjectPlaceholders::class],
)
class RegisteredExpansion {

    @Placeholder("own")
    fun own(player: OfflinePlayer?): Component = Component.text("own")
}

@SpringComponent
class BeanPlaceholders {
    val id = UUID.randomUUID().toString()

    @Placeholder("bean")
    fun bean(player: OfflinePlayer?): Component = Component.text(id)
}

class PlainPlaceholders(private val beanPlaceholders: BeanPlaceholders) : DisposableBean {
    var isDestroyed = false
        private set

    @Placeholder("plain")
    fun plain(player: OfflinePlayer?): Component {
        return Component.text("plain:${beanPlaceholders.id}")
    }

    override fun destroy() {
        isDestroyed = true
    }
}

object ObjectPlaceholders {

    @Placeholder("object")
    fun value(player: OfflinePlayer?): Component = Component.text("object")
}
