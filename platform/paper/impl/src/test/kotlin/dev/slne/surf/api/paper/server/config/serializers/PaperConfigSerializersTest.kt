package dev.slne.surf.api.paper.server.config.serializers

import dev.slne.surf.api.config.ConfigHandles
import dev.slne.surf.api.config.SerializationConfigException
import dev.slne.surf.api.config.serializer.ConfigSerializerCollections
import dev.slne.surf.api.paper.config.type.ConfigLocation
import dev.slne.surf.api.spring.SurfContexts
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.papermc.paper.math.Position
import net.kyori.adventure.key.Key
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.configuration.serialization.ConfigurationSerializable
import org.bukkit.configuration.serialization.ConfigurationSerialization
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.spongepowered.configurate.BasicConfigurationNode
import org.spongepowered.configurate.objectmapping.ConfigSerializable
import org.springframework.beans.factory.getBean
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.*

/**
 * Checks that Paper's config serializers join the root defaults as beans, without a server.
 */
class PaperConfigSerializersTest {

    @TempDir
    lateinit var folder: Path

    private val root = AnnotationConfigApplicationContext().apply {
        scan(
            "dev.slne.surf.api.config.serializer",
            "dev.slne.surf.api.config.type",
            "dev.slne.surf.api.config.impl.serializer",
            "dev.slne.surf.api.paper.server.config.serializers",
        )
        refresh()
        SurfContexts.install(this)
    }

    private val overworld = mockk<World> {
        every { key() } returns Key.key("minecraft:overworld")
    }

    @BeforeEach
    fun registerSerializables() {
        ConfigurationSerialization.registerClass(Spot::class.java)
    }

    @AfterEach
    fun close() {
        ConfigurationSerialization.unregisterClass(Spot::class.java)
        SurfContexts.uninstall()
        root.close()
    }

    @Test
    fun `a specific Paper serializer wins over the root serializer of its supertype`() {
        val serializers = root.getBean<ConfigSerializerCollections>().withRootDefaults(emptyList())

        assertIs<ItemStackSerializer>(serializers.get(ItemStack::class.java))
        assertIs<NamespacedKeySerializer>(serializers.get(NamespacedKey::class.java))
        assertIs<BukkitConfigurationSerializableSerializer>(serializers.get(Location::class.java))
        assertIs<ConfigLocationSerializer>(serializers.get(ConfigLocation::class.java))
        assertIs<BukkitConfigurationSerializableSerializer>(serializers.get(Spot::class.java))
    }

    @Test
    fun `a location and a namespaced key survive a round trip through a file`() {
        val file = folder.resolve("places.yml")

        ConfigHandles.open<Places>(file).close()
        val reloaded = ConfigHandles.open<Places>(file).use { handle -> handle.reload() }

        assertContains(file.readText(), "surf:spawn")
        assertEquals(Places(), reloaded)
    }

    @Test
    fun `a class with both markers reads a 3x file through the object mapper`() {
        val file = folder.resolve("warps.yml")
        file.writeText(THREE_X_WARPS)

        val loaded = ConfigHandles.open<Warps>(file).use { handle -> handle.value }
        val written = file.readText()

        assertEquals(Warp(displayName = "Lobby", maxUses = 7), loaded.main)
        assertContains(written, "display-name: Lobby")
        assertContains(written, "max-uses: 7")
        assertFalse("displayName" in written, "file still holds the Bukkit key")
    }

    @Test
    fun `a class with both markers round-trips through the object mapper`() {
        val file = folder.resolve("warps.yml")
        val warps = Warps(main = Warp(displayName = "Arena", maxUses = 2))

        ConfigHandles.open<Warps>(file).use { handle -> handle.update { warps } }
        val reloaded = ConfigHandles.open<Warps>(file).use { handle -> handle.value }

        assertContains(file.readText(), "display-name: Arena")
        assertEquals(warps, reloaded)
    }

    @Test
    fun `a ConfigurationSerializable without the marker still uses Bukkit serialization`() {
        val file = folder.resolve("warps.yml")

        ConfigHandles.open<Warps>(file).close()
        val reloaded = ConfigHandles.open<Warps>(file).use { handle -> handle.value }

        assertContains(file.readText(), "bukkit-x: 4")
        assertEquals(Warps(), reloaded)
    }

    @Test
    fun `a config location names its world by key and loads without a server`() {
        val file = folder.resolve("config-places.yml")
        file.writeText(NETHER_PLACES)

        val loaded = ConfigHandles.open<ConfigPlaces>(file).use { handle -> handle.value }
        val written = file.readText()

        assertEquals(NETHER_SPAWN, loaded.spawn)
        assertContains(written, "world_key: minecraft:the_nether")
    }

    @Test
    fun `a config location round-trips through a file`() {
        val file = folder.resolve("config-places.yml")

        ConfigHandles.open<ConfigPlaces>(file).use { handle ->
            handle.update { ConfigPlaces(NETHER_SPAWN) }
        }
        val reloaded = ConfigHandles.open<ConfigPlaces>(file).use { handle -> handle.value }

        assertEquals(ConfigPlaces(NETHER_SPAWN), reloaded)
        assertEquals(reloaded, ConfigPlaces(NETHER_SPAWN))
    }

    @Test
    fun `a config location without a world key is rejected`() {
        val file = folder.resolve("config-places.yml")
        file.writeText(WORLDLESS_PLACES)

        val failure = assertFailsWith<SerializationConfigException> {
            ConfigHandles.open<ConfigPlaces>(file)
        }

        assertContains(failure.message.orEmpty(), "'world_key' is missing")
    }

    @Test
    fun `a config location resolves its world when it is used`() {
        val nether = mockk<World>()
        mockkStatic(Bukkit::class)

        try {
            every { Bukkit.getWorld(NETHER_SPAWN.worldKey) } returns nether

            val location = NETHER_SPAWN.toLocation()

            assertTrue(NETHER_SPAWN.isWorldLoaded)
            assertEquals(nether, location.world)
            assertEquals(8.5, location.x)
            assertEquals(10f, location.pitch)

            every { Bukkit.getWorld(NETHER_SPAWN.worldKey) } returns null

            assertFalse(NETHER_SPAWN.isWorldLoaded)
            assertFailsWith<IllegalStateException> { NETHER_SPAWN.toLocation() }
        } finally {
            unmockkStatic(Bukkit::class)
        }
    }

    @Test
    fun `a config location is created from a location in a loaded world`() {
        val location = Location(overworld, 1.0, 2.0, 3.0, 4f, 5f)

        val configLocation = ConfigLocation.of(location)

        assertEquals(Key.key("minecraft:overworld"), configLocation.worldKey)
        assertEquals(Position.fine(1.0, 2.0, 3.0), configLocation.position)
        assertEquals(4f, configLocation.yaw)
        assertEquals(5f, configLocation.pitch)
        assertFailsWith<IllegalArgumentException> {
            ConfigLocation.of(Location(null, 0.0, 0.0, 0.0))
        }
    }

    @Test
    fun `a location resolves its world while it is read`() {
        val nether = world(NETHER_KEY)
        val file = folder.resolve("places.yml")
        file.writeText(NETHER_PLACES)

        val loaded = withLoadedWorlds(NETHER_KEY to nether) {
            ConfigHandles.open<Places>(file).use { handle -> handle.value }
        }

        assertEquals(nether, loaded.spawn.world)
        assertEquals(8.5, loaded.spawn.x)
        assertEquals(-2.25, loaded.spawn.z)
        assertEquals(45f, loaded.spawn.yaw)
        assertEquals(10f, loaded.spawn.pitch)
    }

    @Test
    fun `a location in a world that is not loaded fails the load`() {
        val file = folder.resolve("places.yml")
        file.writeText(NETHER_PLACES)

        val failure = withLoadedWorlds {
            assertFailsWith<SerializationConfigException> { ConfigHandles.open<Places>(file) }
        }

        assertContains(failure.message.orEmpty(), "[spawn]")
        assertContains(failure.message.orEmpty(), "Could not deserialize org.bukkit.Location")
    }

    @Test
    fun `a location in a loaded world is saved by its world key`() {
        val file = folder.resolve("places.yml")
        val spawn = Location(overworld, 1.0, 2.0, 3.0, 4f, 5f)

        val written = withLoadedWorlds(OVERWORLD_KEY to overworld) {
            ConfigHandles.open<Places>(file).use { handle ->
                handle.update { it.copy(spawn = spawn) }
            }

            file.readText()
        }
        val reloaded = withLoadedWorlds(OVERWORLD_KEY to overworld) {
            ConfigHandles.open<Places>(file).use { handle -> handle.value.spawn }
        }

        assertContains(written, "world_key: minecraft:overworld")
        assertFalse(Regex("^\\s*world:", RegexOption.MULTILINE).containsMatchIn(written))
        assertTrue(written.indexOf("spawn:") < written.indexOf("\nkey:"), "spawn moved behind key")
        assertEquals(overworld, reloaded.world)
        assertEquals(1.0, reloaded.x)
        assertEquals(5f, reloaded.pitch)
    }

    @Test
    fun `a location that lost its world is saved without a world key`() {
        val file = folder.resolve("places.yml")
        file.writeText(NETHER_PLACES)

        withLoadedWorlds(NETHER_KEY to world(NETHER_KEY)) {
            ConfigHandles.open<Places>(file).use { handle ->
                handle.update { it.copy(spawn = Location(null, 0.0, 64.0, 0.0)) }
            }
        }
        val reloaded = ConfigHandles.open<Places>(file).use { handle -> handle.value.spawn }

        assertFalse("world_key" in file.readText(), "file still holds the stale world key")
        assertNull(reloaded.world)
    }

    @Test
    fun `a location in the 3x form with a world name is read`() {
        val nether = world(NETHER_KEY)
        val file = folder.resolve("places.yml")
        file.writeText(THREE_X_PLACES_WITH_WORLD)
        mockkStatic(Bukkit::class)

        try {
            every { Bukkit.getWorld("world_nether") } returns nether

            val loaded = ConfigHandles.open<Places>(file).use { handle -> handle.value }

            assertEquals(nether, loaded.spawn.world)
            assertEquals(8.5, loaded.spawn.x)
        } finally {
            unmockkStatic(Bukkit::class)
        }
    }

    @Test
    fun `a nested location keeps Bukkit's form through a round trip`() {
        val file = folder.resolve("markers.yml")
        val world = world(OVERWORLD_KEY)
        mockkStatic(Bukkit::class)

        try {
            every { Bukkit.getWorld(OVERWORLD_KEY) } returns world

            ConfigHandles.open<Markers>(file).use { handle ->
                handle.update { Markers(Marker(Location(world, 1.0, 2.0, 3.0))) }
            }
            val reloaded = ConfigHandles.open<Markers>(file).use { handle -> handle.value }
            val written = file.readText()

            assertContains(written, "==: org.bukkit.Location")
            assertContains(written, "world_key: minecraft:overworld")
            assertEquals(world, reloaded.marker.spot.world)
            assertEquals(2.0, reloaded.marker.spot.y)
        } finally {
            unmockkStatic(Bukkit::class)
        }
    }

    @Test
    fun `a nested location in a world that is not loaded fails the load`() {
        val file = folder.resolve("markers.yml")
        file.writeText(NESTED_BUKKIT_MARKER)
        mockkStatic(Bukkit::class)

        try {
            every { Bukkit.getWorld("world_nether") } returns null

            assertFailsWith<SerializationConfigException> {
                ConfigHandles.open<Markers>(file)
            }
        } finally {
            unmockkStatic(Bukkit::class)
        }
    }

    @Test
    fun `a ConfigurationSerializable keeps nested values through a round trip`() {
        val file = folder.resolve("crates.yml")
        val crates = Crates(Crate("Vault", listOf("a", "b"), mapOf("gold" to 3), Spot(7)))

        ConfigHandles.open<Crates>(file).use { handle -> handle.update { crates } }
        val reloaded = ConfigHandles.open<Crates>(file).use { handle -> handle.value }

        assertEquals(crates, reloaded)
    }

    @Test
    fun `a nested ConfigurationSerializable without a registered alias round-trips`() {
        val file = folder.resolve("shelves.yml")
        val shelves = Shelves(Shelf(Loose(9)))

        ConfigHandles.open<Shelves>(file).use { handle -> handle.update { shelves } }
        val reloaded = ConfigHandles.open<Shelves>(file).use { handle -> handle.value }

        assertFalse("==" in file.readText(), "file holds an alias that cannot be read back")
        assertEquals(shelves, reloaded)
    }

    @Test
    fun `a nested map keeps the type of its keys through a round trip`() {
        val file = folder.resolve("ledgers.yml")
        val ledgers = Ledgers(Ledger(mapOf(1 to "first", 2 to "second")))

        ConfigHandles.open<Ledgers>(file).use { handle -> handle.update { ledgers } }
        val reloaded = ConfigHandles.open<Ledgers>(file).use { handle -> handle.value }

        assertEquals(ledgers, reloaded)
    }

    @Test
    fun `a ConfigurationSerializable clears the keys it no longer writes`() {
        val node = BasicConfigurationNode.root()
        node.node("bukkit-x").set(4)
        node.node("stale").set(1)

        BukkitConfigurationSerializableSerializer().serialize(Spot::class.java, Spot(5), node)

        assertEquals(5, node.node("bukkit-x").int)
        assertTrue(node.node("stale").virtual(), "node still holds the stale key")
    }

    private fun world(key: NamespacedKey): World {
        return mockk<World> {
            every { key() } returns key
        }
    }

    private fun <T> withLoadedWorlds(
        vararg worlds: Pair<NamespacedKey, World>,
        block: () -> T,
    ): T {
        mockkStatic(Bukkit::class)

        try {
            every { Bukkit.getWorld(any<NamespacedKey>()) } returns null

            for ((key, world) in worlds) {
                every { Bukkit.getWorld(key) } returns world
            }

            return block()
        } finally {
            unmockkStatic(Bukkit::class)
        }
    }

    @ConfigSerializable
    data class Warps(
        val main: Warp = Warp(),
        val spot: Spot = Spot(4),
    )

    @ConfigSerializable
    data class Warp(
        val displayName: String = "Spawn",
        val maxUses: Int = 3,
    ) : ConfigurationSerializable {

        override fun serialize(): Map<String, Any> {
            return mapOf("displayName" to displayName, "maxUses" to maxUses)
        }
    }

    data class Spot(val x: Int) : ConfigurationSerializable {

        override fun serialize(): Map<String, Any> = mapOf("bukkit-x" to x)

        companion object {

            @JvmStatic
            @Suppress("unused")
            fun deserialize(args: Map<String, Any>): Spot = Spot(args.getValue("bukkit-x") as Int)
        }
    }

    @ConfigSerializable
    data class Places(
        val spawn: Location = Location(null, 1.5, 64.0, -3.0, 90f, 0f),
        val key: NamespacedKey = NamespacedKey("surf", "spawn"),
    )

    @ConfigSerializable
    data class ConfigPlaces(val spawn: ConfigLocation = NETHER_SPAWN)

    @ConfigSerializable
    data class Crates(val crate: Crate = Crate("Chest", listOf("x"), mapOf("iron" to 1), Spot(2)))

    data class Crate(
        val label: String,
        val tags: List<String>,
        val limits: Map<String, Int>,
        val inner: Spot,
    ) : ConfigurationSerializable {

        override fun serialize(): Map<String, Any> {
            return mapOf("label" to label, "tags" to tags, "limits" to limits, "inner" to inner)
        }

        companion object {

            @JvmStatic
            @Suppress("unused", "UNCHECKED_CAST")
            fun deserialize(args: Map<String, Any>): Crate {
                return Crate(
                    label = args.getValue("label") as String,
                    tags = args.getValue("tags") as List<String>,
                    limits = args.getValue("limits") as Map<String, Int>,
                    inner = args.getValue("inner") as Spot,
                )
            }
        }
    }

    @ConfigSerializable
    data class Shelves(val shelf: Shelf = Shelf(Loose(1)))

    data class Shelf(val loose: Loose) : ConfigurationSerializable {

        override fun serialize(): Map<String, Any> = mapOf("loose" to loose)

        companion object {

            @JvmStatic
            @Suppress("unused", "UNCHECKED_CAST")
            fun deserialize(args: Map<String, Any>): Shelf {
                val form = args.getValue("loose") as Map<String, Any>

                return Shelf(Loose(form.getValue("loose-x") as Int))
            }
        }
    }

    data class Loose(val x: Int) : ConfigurationSerializable {

        override fun serialize(): Map<String, Any> = mapOf("loose-x" to x)
    }

    @ConfigSerializable
    data class Ledgers(val ledger: Ledger = Ledger(mapOf(0 to "zero")))

    data class Ledger(val entries: Map<Int, String>) : ConfigurationSerializable {

        override fun serialize(): Map<String, Any> = mapOf("entries" to entries)

        companion object {

            @JvmStatic
            @Suppress("unused", "UNCHECKED_CAST")
            fun deserialize(args: Map<String, Any>): Ledger {
                return Ledger(args.getValue("entries") as Map<Int, String>)
            }
        }
    }

    @ConfigSerializable
    data class Markers(val marker: Marker = Marker(Location(null, 0.0, 64.0, 0.0)))

    data class Marker(val spot: Location) : ConfigurationSerializable {

        override fun serialize(): Map<String, Any> = mapOf("spot" to spot)

        companion object {

            @JvmStatic
            @Suppress("unused")
            fun deserialize(args: Map<String, Any>): Marker {
                return Marker(args.getValue("spot") as Location)
            }
        }
    }

    private companion object {
        val NETHER_KEY = NamespacedKey("minecraft", "the_nether")

        val OVERWORLD_KEY = NamespacedKey("minecraft", "overworld")

        val NETHER_SPAWN = ConfigLocation(
            worldKey = Key.key("minecraft:the_nether"),
            position = Position.fine(8.5, 70.0, -2.25),
            yaw = 45f,
            pitch = 10f,
        )

        val WORLDLESS_PLACES = """
            spawn:
              x: 8.5
              y: 70.0
              z: -2.25
        """.trimIndent()

        val THREE_X_WARPS = """
            main:
              display-name: Lobby
              max-uses: 7
        """.trimIndent()

        val NETHER_PLACES = """
            spawn:
              world_key: minecraft:the_nether
              x: 8.5
              y: 70.0
              z: -2.25
              yaw: 45.0
              pitch: 10.0
        """.trimIndent()

        val THREE_X_PLACES_WITH_WORLD = """
            spawn:
              world: world_nether
              x: 8.5
              y: 70.0
              z: -2.25
              yaw: 45.0
              pitch: 10.0
        """.trimIndent()

        val NESTED_BUKKIT_MARKER = """
            marker:
              spot:
                ==: org.bukkit.Location
                world: world_nether
                x: 8.5
                y: 70.0
                z: -2.25
        """.trimIndent()
    }
}
