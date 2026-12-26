package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import io.mockk.mockk
import net.minecraft.server.players.CachedUserNameToIdResolver
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.*
import kotlin.io.path.writeText
import kotlin.test.*

@Suppress("ClassName")
class V26_3SurfPaperNmsUserCacheBridgeImplTest {

    private val bridge = V26_3SurfPaperNmsUserCacheBridgeImpl()

    @Test
    fun `the names of the user cache keep their spelling`(@TempDir directory: Path) {
        val cache = userCache(directory)

        val names = bridge.namesIn(cache)

        assertEquals(listOf("Notch", "jeb_"), names.sorted())
    }

    @Test
    fun `an expired entry is not listed`(@TempDir directory: Path) {
        val cache = userCache(directory)

        val names = bridge.namesIn(cache)

        assertFalse("Steve" in names)
    }

    @Test
    fun `a cached name is resolved ignoring case`(@TempDir directory: Path) {
        val cache = userCache(directory)

        val uuid = bridge.uuidIn(cache, "nOTCH")

        assertEquals(UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"), uuid)
    }

    @Test
    fun `an expired entry resolves to no player`(@TempDir directory: Path) {
        val cache = userCache(directory)

        assertNull(bridge.uuidIn(cache, "Steve"))
    }

    @Test
    fun `it holds the UUID of a cached player but not of an expired entry`(
        @TempDir directory: Path,
    ) {
        val cache = userCache(directory)

        assertTrue(bridge.holds(cache, UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5")))
        assertFalse(bridge.holds(cache, UUID.fromString("8667ba71-b85a-4004-af54-457a9734eed7")))
        assertFalse(bridge.holds(cache, UUID.randomUUID()))
    }

    private fun userCache(directory: Path): CachedUserNameToIdResolver {
        val file = directory.resolve("usercache.json")
        file.writeText(
            """
            [
              {
                "uuid": "069a79f4-44e9-4726-a5be-fca90e38aaf5",
                "name": "Notch",
                "expiresOn": "2100-01-01 00:00:00 +0000"
              },
              {
                "uuid": "853c80ef-3c37-49fd-aa49-938b674adae6",
                "name": "jeb_",
                "expiresOn": "2100-01-01 00:00:00 +0000"
              },
              {
                "uuid": "8667ba71-b85a-4004-af54-457a9734eed7",
                "name": "Steve",
                "expiresOn": "2000-01-01 00:00:00 +0000"
              }
            ]
            """.trimIndent(),
        )

        return CachedUserNameToIdResolver(mockk(), file.toFile())
    }
}
