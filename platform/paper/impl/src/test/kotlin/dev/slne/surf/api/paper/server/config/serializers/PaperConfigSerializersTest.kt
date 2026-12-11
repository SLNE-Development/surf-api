package dev.slne.surf.api.paper.server.config.serializers

import dev.slne.surf.api.config.ConfigHandles
import dev.slne.surf.api.config.serializer.ConfigSerializerCollections
import dev.slne.surf.api.spring.SurfContexts
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.configuration.serialization.ConfigurationSerializable
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.spongepowered.configurate.objectmapping.ConfigSerializable
import org.springframework.beans.factory.getBean
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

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

    @AfterEach
    fun close() {
        SurfContexts.uninstall()
        root.close()
    }

    @Test
    fun `a specific Paper serializer wins over the root serializer of its supertype`() {
        val serializers = root.getBean<ConfigSerializerCollections>().withRootDefaults(emptyList())

        assertIs<ItemStackSerializer>(serializers.get(ItemStack::class.java))
        assertIs<NamespacedKeySerializer>(serializers.get(NamespacedKey::class.java))
        assertIs<BukkitConfigurationSerializableSerializer>(serializers.get(Location::class.java))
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

    private companion object {
        val THREE_X_WARPS = """
            main:
              display-name: Lobby
              max-uses: 7
        """.trimIndent()
    }
}
