package dev.slne.surf.api.paper.server.impl.sidebar

import dev.slne.surf.api.paper.nms.common.scoreboard.PlayerNmsScoreboardFactory
import dev.slne.surf.api.paper.sidebar.*
import org.bukkit.plugin.Plugin
import org.springframework.stereotype.Service

@Service
class SurfSidebarFactoryImpl(
    private val registry: SidebarRegistry,
    private val scoreboards: PlayerNmsScoreboardFactory,
) : SurfSidebarFactory {

    override fun createSidebar(
        plugin: Plugin,
        block: SidebarBuilder.() -> Unit,
    ): SurfViewerSidebar {
        val builder = SidebarBuilderImpl().apply(block)

        val sidebar = SurfViewerSidebarImpl(plugin, builder.definition(), registry, scoreboards)

        return registry.register(sidebar)
    }

    override fun createAutoUpdatingSidebar(
        plugin: Plugin,
        block: AutoUpdatingSidebarBuilder.() -> Unit,
    ): SurfAutoUpdatingSidebar {
        val builder = AutoUpdatingSidebarBuilderImpl().apply(block)

        val sidebar = SurfAutoUpdatingSidebarImpl(
            plugin,
            builder.definition(),
            registry,
            scoreboards,
            builder.updateInterval,
        )

        return registry.register(sidebar)
    }

    override fun createGlobalSidebar(
        plugin: Plugin,
        block: AutoUpdatingSidebarBuilder.() -> Unit,
    ): SurfGlobalSidebar {
        val builder = AutoUpdatingSidebarBuilderImpl().apply(block)

        val sidebar = SurfGlobalSidebarImpl(
            plugin,
            builder.definition(),
            registry,
            scoreboards,
            builder.updateInterval,
        )

        return registry.register(sidebar)
    }
}
