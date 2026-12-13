@file:OptIn(NmsUseWithCaution::class)
@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.api.nms.bridges

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsEntityBridge
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsPlayerBridge
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsPortalBridge
import dev.slne.surf.api.paper.nms.bridges.packets.entity.SignBlockUpdateSettings
import dev.slne.surf.api.paper.nms.bridges.packets.entity.SurfPaperNmsSpawnPackets
import dev.slne.surf.api.paper.nms.bridges.packets.player.SurfPaperNmsPlayerPackets
import dev.slne.surf.api.paper.nms.bridges.packets.player.toast.Toast
import dev.slne.surf.api.paper.nms.bridges.packets.player.toast.toast
import io.papermc.paper.math.BlockPosition
import io.papermc.paper.math.FinePosition
import net.kyori.adventure.text.Component
import org.bukkit.World
import org.bukkit.block.sign.Side
import org.bukkit.entity.Player
import org.bukkit.util.BoundingBox
import kotlin.test.*

class NmsBridgeSignatureTest {

    private fun parameterTypes(type: Class<*>, name: String): List<List<Class<*>>> {
        return type.methods
            .filter { it.name == name && !it.isSynthetic }
            .map { it.parameterTypes.toList() }
    }

    @Test
    fun `the portal search takes a block position and a bounding box`() {
        val signatures = parameterTypes(
            SurfPaperNmsPortalBridge::class.java,
            "findNearestNetherPortal",
        )

        assertEquals(
            listOf(
                listOf(
                    World::class.java,
                    BlockPosition::class.java,
                    Int::class.java,
                    BoundingBox::class.java,
                ),
            ),
            signatures,
        )
    }

    @Test
    fun `the portal creation takes a block position`() {
        val signatures = parameterTypes(SurfPaperNmsPortalBridge::class.java, "createNetherPortal")

        assertEquals(
            listOf(
                listOf(
                    World::class.java,
                    BlockPosition::class.java,
                    Boolean::class.java,
                    Int::class.java,
                ),
            ),
            signatures,
        )
    }

    @Test
    fun `restoring a vehicle takes a fine position`() {
        val signatures = parameterTypes(SurfPaperNmsEntityBridge::class.java, "restoreVehicle")

        assertEquals(
            listOf(
                listOf(
                    World::class.java,
                    ByteArray::class.java,
                    FinePosition::class.java,
                    Float::class.java,
                    Float::class.java,
                ),
            ),
            signatures,
        )
    }

    @Test
    fun `the sign editor takes a side`() {
        val signatures = parameterTypes(SurfPaperNmsPlayerPackets::class.java, "openSignEditor")

        assertEquals(listOf(listOf(BlockPosition::class.java, Side::class.java)), signatures)
    }

    @Test
    fun `a sign update takes a block position and no entity id`() {
        val signatures = parameterTypes(SurfPaperNmsSpawnPackets::class.java, "updateSign")

        assertEquals(2, signatures.size)

        for (signature in signatures) {
            assertEquals(2, signature.size)
            assertSame(BlockPosition::class.java, signature.first())
        }
    }

    @Test
    fun `the tracking functions take only the player`() {
        val names = listOf(
            "removeAllTrackedEntities",
            "removeAllTrackedPlayers",
            "restoreAllTrackedEntities",
            "restoreAllTrackedPlayers",
            "resyncVehicleState",
        )

        for (name in names) {
            val signatures = parameterTypes(SurfPaperNmsPlayerBridge::class.java, name)

            assertEquals(listOf(listOf(Player::class.java)), signatures, name)
        }
    }

    @Test
    fun `a sign text is set for the front or the back side`() {
        val front = SignBlockUpdateSettings.SignText.create { line1 = Component.text("front") }
        val back = SignBlockUpdateSettings.SignText.create { line1 = Component.text("back") }
        val settings = SignBlockUpdateSettings.create {
            setText(front, Side.FRONT)
            setText(back, Side.BACK)
        }

        assertSame(front, settings.frontText)
        assertSame(back, settings.backText)
    }

    @Test
    fun `the toast builder is not nested in the companion`() {
        val nested = Toast::class.java.declaredClasses.map { it.simpleName }

        assertTrue("Builder" in nested)
        assertFalse("Companion" in nested)
    }

    @Test
    fun `a toast without an icon fails`() {
        assertFailsWith<IllegalStateException> {
            toast { title(Component.text("title")) }
        }
    }
}
