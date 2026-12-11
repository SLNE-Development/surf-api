package dev.slne.surf.api.paper.server.impl.sidebar

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.common.util.runAtFixedRate
import dev.slne.surf.api.paper.nms.common.scoreboard.PlayerNmsScoreboard
import dev.slne.surf.api.paper.nms.common.scoreboard.PlayerNmsScoreboardFactory
import dev.slne.surf.api.paper.sidebar.*
import dev.slne.surf.api.paper.util.forEachPlayer
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.time.Duration

abstract class SurfSidebarImpl(
    final override val plugin: Plugin,
    private val definition: SidebarDefinition,
    private val registry: SidebarRegistry,
    private val scoreboards: PlayerNmsScoreboardFactory,
) : SurfSidebar {
    private val sessions = ConcurrentHashMap<UUID, ViewerSession>()
    private val lifecycleLock = Any()

    @Volatile
    private var closed = false

    protected val scope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.Default +
            CoroutineName("surf-sidebar-${plugin.name}") +
            CoroutineExceptionHandler { _, e ->
                log.atWarning()
                    .withCause(e)
                    .log("Uncaught exception in sidebar of %s", plugin.name)
            },
    )

    private val sharedTitle = definition.title as? SidebarTitle.Shared
    private val sharedEntries = definition.entries.filterIsInstance<SidebarEntry.Shared>()
    private val hasSharedContent = sharedTitle != null || sharedEntries.isNotEmpty()
    private val sharedRefreshRequests = Channel<Unit>(Channel.CONFLATED)

    private val ready = CompletableDeferred<Unit>()

    private var isActivated = false

    override val viewers: Collection<Player>
        get() = sessions.values.map { it.player }

    override val isClosed: Boolean
        get() = closed

    protected val isActive: Boolean
        get() = synchronized(lifecycleLock) { isActivated && !closed }

    /**
     * Starts the sidebar's background work and lets its viewers render for the first time.
     *
     * Called once the owner is enabled; calls after the first and after [close] do nothing.
     */
    fun activate() {
        synchronized(lifecycleLock) {
            if (closed || isActivated) return

            isActivated = true
        }

        if (hasSharedContent) {
            launchSharedRefresh()
        } else {
            ready.complete(Unit)
        }

        onActivated()
    }

    /**
     * Starts what the subclass runs only for an active sidebar.
     */
    protected open fun onActivated() {}

    private fun launchSharedRefresh() {
        scope.launch {
            sharedRefreshRequests.consumeEach {
                refreshSharedContent()
                ready.complete(Unit)

                for (session in sessions.values) {
                    session.requestRender()
                }
            }
        }

        sharedRefreshRequests.trySend(Unit)
    }

    override fun update() {
        if (closed) return

        for (animation in definition.animations) {
            animation.nextFrame()
        }

        if (!hasSharedContent) {
            for (session in sessions.values) {
                session.requestRender()
            }
        } else {
            sharedRefreshRequests.trySend(Unit)
        }
    }

    private suspend fun refreshSharedContent() {
        if (sharedTitle != null) {
            val rendered = renderShared("title") { sharedTitle.render() }

            if (rendered != null && rendered != sharedTitle.current) {
                sharedTitle.current = rendered
            }
        }

        for (entry in sharedEntries) {
            val rendered = renderShared("line") { entry.render() } ?: continue

            val previous = entry.current
            entry.current = List(rendered.size) { index ->
                val line = rendered[index]
                val old = previous.getOrNull(index)
                if (old != null && old == line) old else line
            }
        }
    }

    private inline fun <T : Any> renderShared(content: String, render: () -> T): T? {
        return try {
            render()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.atWarning()
                .atMostEvery(10, TimeUnit.SECONDS)
                .withCause(e)
                .log("Failed to render shared sidebar %s of %s", content, plugin.name)
            null
        }
    }

    override fun close() {
        synchronized(lifecycleLock) {
            if (closed) return

            closed = true
        }

        registry.remove(this)
        scope.cancel()

        for (session in sessions.values) {
            session.close()
        }

        sessions.clear()
    }

    open fun onPlayerJoin(player: Player) {
    }

    fun onPlayerQuit(player: Player) {
        val session = sessions[player.uniqueId] ?: return

        if (session.player === player && sessions.remove(player.uniqueId, session)) {
            session.close()
        }
    }

    protected fun addViewerInternal(player: Player) {
        check(addViewerIfOpen(player)) { "Sidebar is closed" }
    }

    /**
     * Adds [player] as a viewer unless the sidebar is closed.
     *
     * The session holds the player's sidebar slot before it first renders, so it cannot be covered
     * by the session it replaces on the slot.
     *
     * @return `false` if the sidebar is closed
     */
    protected fun addViewerIfOpen(player: Player): Boolean {
        synchronized(lifecycleLock) {
            if (closed) return false

            val existing = sessions[player.uniqueId]

            if (existing != null) {
                if (existing.player === player) return true

                existing.close()
            }

            val session = ViewerSession(player)

            registry.claimSlot(player.uniqueId, session)
            sessions[player.uniqueId] = session
            session.requestRender()

            return true
        }
    }

    protected fun removeViewerInternal(player: Player) {
        sessions.remove(player.uniqueId)?.close()
    }

    protected fun launchUpdater(interval: Duration) {
        scope.runAtFixedRate(
            interval,
            initialDelay = interval,
            taskName = "surf-sidebar-${plugin.name}",
        ) {
            update()
        }
    }

    private inner class ViewerSession(val player: Player) : SidebarSlotHolder {
        private val renderRequests = Channel<Unit>(Channel.CONFLATED)

        private val scoreboard: PlayerNmsScoreboard = scoreboards.create(player)
        private var closed = false

        private val renderJob = scope.launch {
            for (request in renderRequests) {
                render()
            }
        }

        fun requestRender() {
            renderRequests.trySend(Unit)
        }

        private suspend fun render() {
            if (!player.isConnected) {
                if (sessions.remove(player.uniqueId, this)) {
                    close()
                }

                return
            }

            ready.await()

            val title: Component
            val lines: List<SidebarLine>

            try {
                title = renderTitle()
                lines = renderLines()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.atWarning()
                    .atMostEvery(10, TimeUnit.SECONDS)
                    .withCause(e)
                    .log("Failed to render sidebar of %s for %s", plugin.name, player.name)

                return
            }

            synchronized(this) {
                if (!closed) {
                    scoreboard.update(title, lines)
                }
            }
        }

        private suspend fun renderTitle(): Component {
            return when (val title = definition.title) {
                is SidebarTitle.Static -> title.title
                is SidebarTitle.Rendered -> title.render(player)
                is SidebarTitle.Shared -> title.current
            }
        }

        private suspend fun renderLines(): List<SidebarLine> {
            val maxLines = definition.maxLines
            val lines = ArrayList<SidebarLine>(maxLines)

            for (entry in definition.entries) {
                if (lines.size == maxLines) break

                when (entry) {
                    is SidebarEntry.Static -> lines.add(entry.line)
                    is SidebarEntry.Line -> lines.add(entry.render(player))
                    is SidebarEntry.Animated -> lines.add(entry.animation.currentFrame)
                    is SidebarEntry.Lines -> for (line in entry.render(player)) {
                        if (lines.size == maxLines) break

                        lines.add(line)
                    }

                    is SidebarEntry.Shared -> for (line in entry.current) {
                        if (lines.size == maxLines) break

                        lines.add(line)
                    }
                }
            }

            return lines
        }

        override fun moveToForeground() {
            synchronized(this) {
                scoreboard.moveToForeground()
            }
        }

        override fun moveToBackground() {
            synchronized(this) {
                scoreboard.moveToBackground()
            }
        }

        fun close() {
            renderJob.cancel()

            synchronized(this) {
                closed = true
                scoreboard.delete()
            }

            registry.releaseSlot(player.uniqueId, this)
        }
    }

    companion object {
        private val log = logger()
    }
}

open class SurfViewerSidebarImpl(
    plugin: Plugin,
    definition: SidebarDefinition,
    registry: SidebarRegistry,
    scoreboards: PlayerNmsScoreboardFactory,
) : SurfSidebarImpl(plugin, definition, registry, scoreboards), SurfViewerSidebar {

    override fun addViewer(player: Player) {
        addViewerInternal(player)
    }

    override fun removeViewer(player: Player) {
        removeViewerInternal(player)
    }
}

class SurfAutoUpdatingSidebarImpl(
    plugin: Plugin,
    definition: SidebarDefinition,
    registry: SidebarRegistry,
    scoreboards: PlayerNmsScoreboardFactory,
    override val updateInterval: Duration,
) : SurfViewerSidebarImpl(plugin, definition, registry, scoreboards), SurfAutoUpdatingSidebar {

    override fun onActivated() {
        super.onActivated()

        launchUpdater(updateInterval)
    }
}

class SurfGlobalSidebarImpl(
    plugin: Plugin,
    definition: SidebarDefinition,
    registry: SidebarRegistry,
    scoreboards: PlayerNmsScoreboardFactory,
    override val updateInterval: Duration,
) : SurfSidebarImpl(plugin, definition, registry, scoreboards), SurfGlobalSidebar {

    override fun onActivated() {
        super.onActivated()

        forEachPlayer { player -> addViewerIfOpen(player) }
        launchUpdater(updateInterval)
    }

    override fun onPlayerJoin(player: Player) {
        if (isActive) {
            addViewerIfOpen(player)
        }
    }
}
