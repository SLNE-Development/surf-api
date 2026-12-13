@file:OptIn(ExperimentalVisualizerApi::class)
@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer

import dev.slne.surf.api.paper.server.impl.visualizer.visualizer.VisualizerListener
import dev.slne.surf.api.paper.visualizer.visualizer.ExperimentalVisualizerApi
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerArea
import io.papermc.paper.math.Position
import org.bukkit.Location
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.plugin.Plugin
import kotlin.test.*

class VisualizerLifecycleTest {

    private val environment = VisualizerTestEnvironment()
    private val corner = Position.fine(1.0, 2.0, 3.0)

    @AfterTest
    fun cleanUp() {
        environment.close()
    }

    @Test
    fun `adding an area corner after close throws`() {
        val area = closedArea()

        assertFailsWith<IllegalStateException> { area.addCornerLocation(corner) }
    }

    @Test
    fun `removing an area corner after close throws`() {
        val area = closedArea()

        assertFailsWith<IllegalStateException> { area.removeCornerLocation(corner) }
    }

    @Test
    fun `clearing the area corners after close throws`() {
        val area = closedArea()

        assertFailsWith<IllegalStateException> { area.clearCornerLocations() }
    }

    @Test
    fun `setting the area corners after close throws`() {
        val area = closedArea()

        assertFailsWith<IllegalStateException> { area.setCornerLocations(listOf(corner)) }
    }

    @Test
    fun `assigning the area settings after close throws`() {
        val area = closedArea()

        assertFailsWith<IllegalStateException> { area.settings = environment.settings() }
    }

    @Test
    fun `changing the area settings in place after close throws`() {
        val area = closedArea()

        assertFailsWith<IllegalStateException> { area.settings { } }
    }

    @Test
    fun `disabling a plugin closes its single, multi and area visualizers`() {
        val plugin = environment.plugin()
        val single = environment.registry.createSingleLocationVisualizer(plugin, location())
        val multi = environment.registry.createMultiLocationVisualizer(plugin, environment.world)
        val area = areaVisualizer(plugin)

        disable(plugin)

        assertTrue(single.isClosed())
        assertTrue(multi.isClosed())
        assertTrue(area.isClosed())
    }

    @Test
    fun `disabling a plugin leaves the visualizers of other plugins open`() {
        val disabled = environment.plugin()
        val other = environment.plugin()
        val single = environment.registry.createSingleLocationVisualizer(other, location())
        val multi = environment.registry.createMultiLocationVisualizer(other, environment.world)
        val area = areaVisualizer(other)

        disable(disabled)

        assertFalse(single.isClosed())
        assertFalse(multi.isClosed())
        assertFalse(area.isClosed())
    }

    @Test
    fun `a closed area visualizer is no longer registered`() {
        val plugin = environment.plugin()
        val area = areaVisualizer(plugin)

        disable(plugin)

        assertNull(environment.registry.getByUid(area.uid))
    }

    @Test
    fun `closing an area visualizer on plugin disable rejects its later changes`() {
        val plugin = environment.plugin()
        val area = areaVisualizer(plugin)

        disable(plugin)

        assertFailsWith<IllegalStateException> { area.addCornerLocation(corner) }
    }

    private fun disable(plugin: Plugin) {
        VisualizerListener(environment.registry).onPluginDisable(PluginDisableEvent(plugin))
    }

    private fun location(): Location {
        return Location(environment.world, 0.0, 0.0, 0.0)
    }

    private fun areaVisualizer(plugin: Plugin): SurfVisualizerArea {
        return environment.registry.createAreaVisualizer(
            plugin = plugin,
            world = environment.world,
            initialSettings = environment.settings(),
        )
    }

    private fun closedArea(): SurfVisualizerArea {
        val area = areaVisualizer(environment.plugin())
        area.close()

        return area
    }
}
