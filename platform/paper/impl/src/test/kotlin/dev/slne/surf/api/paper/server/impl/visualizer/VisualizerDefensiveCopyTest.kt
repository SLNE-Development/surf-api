@file:OptIn(ExperimentalVisualizerApi::class)
@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer

import dev.slne.surf.api.paper.server.impl.visualizer.visualizer.SurfVisualizerMultipleLocationsImpl
import dev.slne.surf.api.paper.server.impl.visualizer.visualizer.SurfVisualizerSingleLocationImpl
import dev.slne.surf.api.paper.visualizer.visualizer.ExperimentalVisualizerApi
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerArea
import io.papermc.paper.math.Position
import org.bukkit.Location
import org.spongepowered.math.vector.Vector3f
import kotlin.test.*

class VisualizerDefensiveCopyTest {

    private val environment = VisualizerTestEnvironment()
    private val plugin = environment.plugin()

    @AfterTest
    fun cleanUp() {
        environment.close()
    }

    @Test
    fun `a single visualizer ignores a change to the location it was created with`() {
        val passed = Location(environment.world, 1.0, 2.0, 3.0)
        val visualizer = singleVisualizer(passed)

        passed.add(10.0, 10.0, 10.0)

        assertEquals(Location(environment.world, 1.0, 2.0, 3.0), visualizer.location)
    }

    @Test
    fun `a single visualizer ignores a change to a location assigned to it`() {
        val visualizer = singleVisualizer(Location(environment.world, 0.0, 0.0, 0.0))
        val assigned = Location(environment.world, 4.0, 5.0, 6.0)
        visualizer.location = assigned

        assigned.add(10.0, 10.0, 10.0)

        assertEquals(Location(environment.world, 4.0, 5.0, 6.0), visualizer.location)
    }

    @Test
    fun `a single visualizer hands out a copy of its location`() {
        val visualizer = singleVisualizer(Location(environment.world, 1.0, 2.0, 3.0))

        visualizer.location.add(10.0, 10.0, 10.0)

        assertEquals(Location(environment.world, 1.0, 2.0, 3.0), visualizer.location)
    }

    @Test
    fun `a single visualizer ignores a change to the settings assigned to it`() {
        val visualizer = singleVisualizer(Location(environment.world, 0.0, 0.0, 0.0))
        val assigned = environment.settings()
        visualizer.settings = assigned

        assigned.scale = Vector3f(2f, 2f, 2f)

        assertNull(visualizer.settings.scale)
    }

    @Test
    fun `a single visualizer copies the block data of the settings assigned to it`() {
        val visualizer = singleVisualizer(Location(environment.world, 0.0, 0.0, 0.0))
        val assigned = environment.settings()
        visualizer.settings = assigned

        assertNotSame(assigned.blockData, visualizer.settings.blockData)
    }

    @Test
    fun `a single visualizer hands out a copy of its settings`() {
        val visualizer = singleVisualizer(Location(environment.world, 0.0, 0.0, 0.0))

        visualizer.settings.scale = Vector3f(2f, 2f, 2f)

        assertNull(visualizer.settings.scale)
    }

    @Test
    fun `a multi visualizer ignores a change to a location passed to it`() {
        val visualizer = multiVisualizer()
        val passed = Location(environment.world, 1.0, 2.0, 3.0)
        visualizer.addVisualLocation(passed, environment.settings())

        passed.add(10.0, 10.0, 10.0)

        assertEquals(setOf(Position.fine(1.0, 2.0, 3.0)), visualizer.visualLocations)
    }

    @Test
    fun `a multi visualizer removes a position that a location equals in coordinates`() {
        val visualizer = multiVisualizer()
        visualizer.addVisualLocation(Position.fine(1.0, 2.0, 3.0), environment.settings())

        visualizer.removeVisualLocation(Location(environment.world, 1.0, 2.0, 3.0))

        assertTrue(visualizer.visualLocations.isEmpty())
    }

    @Test
    fun `a multi visualizer ignores a change to the settings passed to it`() {
        val visualizer = multiVisualizer()
        val passed = environment.settings()
        visualizer.addVisualLocation(Position.fine(1.0, 2.0, 3.0), passed)

        passed.scale = Vector3f(2f, 2f, 2f)

        val spawned = environment.spawnedSettingsFor(visualizer).single()
        assertNull(spawned.scale)
        assertNotSame(passed.blockData, spawned.blockData)
    }

    @Test
    fun `a multi visualizer copies the settings of every location passed in a collection`() {
        val visualizer = multiVisualizer()
        val shared = environment.settings()
        visualizer.addVisualLocations(
            listOf(
                Position.fine(1.0, 2.0, 3.0) to shared,
                Position.fine(2.0, 2.0, 3.0) to shared,
            ),
        )

        shared.scale = Vector3f(2f, 2f, 2f)

        val spawned = environment.spawnedSettingsFor(visualizer)
        assertEquals(2, spawned.size)
        assertTrue(spawned.all { settings -> settings.scale == null })
        assertTrue(spawned.none { settings -> settings === shared })
    }

    @Test
    fun `an area visualizer ignores a change to a corner passed at creation`() {
        val passed = Location(environment.world, 1.0, 2.0, 3.0)
        val area = environment.registry.createAreaVisualizer(
            plugin = plugin,
            world = environment.world,
            initialSettings = environment.settings(),
            initialCorners = listOf(passed),
        )

        passed.add(10.0, 10.0, 10.0)

        assertEquals(setOf(Position.fine(1.0, 2.0, 3.0)), area.cornerLocations)
    }

    @Test
    fun `an area visualizer ignores a change to a corner added later`() {
        val area = areaVisualizer()
        val passed = Location(environment.world, 1.0, 2.0, 3.0)
        area.addCornerLocation(passed)

        passed.add(10.0, 10.0, 10.0)

        assertEquals(setOf(Position.fine(1.0, 2.0, 3.0)), area.cornerLocations)
    }

    @Test
    fun `an area visualizer removes a corner that a location equals in coordinates`() {
        val area = areaVisualizer()
        area.addCornerLocation(Position.fine(1.0, 2.0, 3.0))

        area.removeCornerLocation(Location(environment.world, 1.0, 2.0, 3.0))

        assertTrue(area.cornerLocations.isEmpty())
    }

    @Test
    fun `an area visualizer ignores a change to the settings assigned to it`() {
        val area = areaVisualizer()
        val assigned = environment.settings()
        area.settings = assigned

        assigned.scale = Vector3f(2f, 2f, 2f)

        assertNull(area.settings.scale)
        assertNotSame(assigned.blockData, area.settings.blockData)
    }

    @Test
    fun `an area visualizer hands out a copy of its settings`() {
        val area = areaVisualizer()

        area.settings.scale = Vector3f(2f, 2f, 2f)

        assertNull(area.settings.scale)
    }

    private fun singleVisualizer(location: Location): SurfVisualizerSingleLocationImpl {
        return SurfVisualizerSingleLocationImpl(plugin, location, environment.settings())
    }

    private fun multiVisualizer(): SurfVisualizerMultipleLocationsImpl {
        return environment.registry.createMultiLocationVisualizer(plugin, environment.world)
    }

    private fun areaVisualizer(): SurfVisualizerArea {
        return environment.registry.createAreaVisualizer(
            plugin = plugin,
            world = environment.world,
            initialSettings = environment.settings(),
        )
    }
}
