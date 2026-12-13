@file:OptIn(NmsUseWithCaution::class)
@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsCommonBridge
import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import dev.slne.surf.api.paper.nms.bridges.packets.entity.SurfPaperNmsSpawnPackets
import dev.slne.surf.api.paper.region.TickThreadGuard
import dev.slne.surf.api.paper.server.coroutine.surfDispatchers
import dev.slne.surf.api.paper.server.coroutine.surfScope
import dev.slne.surf.api.paper.server.impl.visualizer.visualizer.SurfVisualizerMultipleLocationsImpl
import dev.slne.surf.api.paper.server.impl.visualizer.visualizer.defaultVisualizerSettings
import io.mockk.*
import io.papermc.paper.math.FinePosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.data.BlockData
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.*
import java.util.concurrent.atomic.AtomicInteger

private const val SURF_COROUTINES_FILE = "dev.slne.surf.api.paper.server.coroutine.SurfCoroutinesKt"
private const val VISUALIZER_SETTINGS_FILE =
    "dev.slne.surf.api.paper.server.impl.visualizer.visualizer.VisualizerSettingsKt"

/**
 * Stands in for the server statics a visualizer reaches, so a test builds visualizers without a
 * server.
 *
 * Block data are mocks whose `clone()` returns another mock, so a test tells a copy from the
 * original by identity. The coroutine scope of the area visualizers runs on
 * `Dispatchers.Unconfined`. The packets a visualizer spawns are not sent anywhere;
 * [spawnedSettingsFor] reports the settings they were built from.
 */
internal class VisualizerTestEnvironment : AutoCloseable {
    val registry = SurfBukkitVisualizerApiImpl()
    val world: World = mockk(relaxed = true)

    private val entityIds = AtomicInteger()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val spawnedSettings = ArrayList<BlockDisplaySettings>()

    init {
        mockkStatic(Bukkit::class)
        every { Bukkit.createBlockData(any<Material>()) } answers { blockData() }
        every { Bukkit.isPrimaryThread() } returns true

        mockkObject(SurfPaperNmsCommonBridge.Companion)
        every { SurfPaperNmsCommonBridge.instance } returns mockk {
            every { nextEntityId() } answers { entityIds.incrementAndGet() }
        }

        mockkObject(SurfPaperNmsSpawnPackets.Companion)
        every { SurfPaperNmsSpawnPackets.instance } returns mockk(relaxed = true) {
            every {
                spawnBlockDisplay(any(), any<FinePosition>(), any<BlockDisplaySettings>())
            } answers {
                spawnedSettings += arg<BlockDisplaySettings>(2)
                mockk(relaxed = true)
            }
        }

        mockkObject(PacketOperation.Companion)
        every { PacketOperation.start() } answers { mockk(relaxed = true) }

        mockkObject(TickThreadGuard.Companion)
        every { TickThreadGuard.instance } returns mockk(relaxed = true)

        mockkObject(SurfBukkitVisualizerApiImpl.Companion)
        every { SurfBukkitVisualizerApiImpl.instance } returns registry

        mockkStatic(VISUALIZER_SETTINGS_FILE)
        every { defaultVisualizerSettings() } answers { settings() }

        mockkStatic(SURF_COROUTINES_FILE)
        every { surfScope } returns scope
        every { surfDispatchers } returns mockk {
            every { main } returns Dispatchers.Unconfined
        }
    }

    fun blockData(): BlockData {
        return mockk { every { clone() } answers { blockData() } }
    }

    fun plugin(): Plugin {
        return mockk(relaxed = true)
    }

    /**
     * Settings with a block data mock, the stand-in for the default block data a real server
     * provides.
     */
    fun settings(): BlockDisplaySettings {
        return BlockDisplaySettings.create { blockData = blockData() }
    }

    /**
     * Shows [visualizer] to a player whose client holds the chunk at 0, 0, and returns the
     * settings of every block display that was spawned for it.
     */
    fun spawnedSettingsFor(
        visualizer: SurfVisualizerMultipleLocationsImpl,
    ): List<BlockDisplaySettings> {
        val viewer = mockk<Player>(relaxed = true) {
            every { uniqueId } returns UUID.randomUUID()
        }
        val chunk = mockk<Chunk>(relaxed = true) {
            every { x } returns 0
            every { z } returns 0
            every { world } returns this@VisualizerTestEnvironment.world
        }

        spawnedSettings.clear()
        visualizer.startVisualizing()
        visualizer.onPlayerReceiveChunk(viewer, chunk)

        return spawnedSettings.toList()
    }

    override fun close() {
        scope.cancel()
        unmockkStatic(SURF_COROUTINES_FILE)
        unmockkStatic(VISUALIZER_SETTINGS_FILE)
        unmockkObject(SurfBukkitVisualizerApiImpl.Companion)
        unmockkObject(TickThreadGuard.Companion)
        unmockkObject(PacketOperation.Companion)
        unmockkObject(SurfPaperNmsSpawnPackets.Companion)
        unmockkObject(SurfPaperNmsCommonBridge.Companion)
        unmockkStatic(Bukkit::class)
    }
}
