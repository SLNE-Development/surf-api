package dev.slne.surf.api.paper.server.impl.inventory.temporary

import dev.slne.surf.api.paper.inventory.temporary.TemporaryInventoryEndCause
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import io.mockk.*
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.PlayerInventory
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.*
import kotlin.test.assertFalse

/**
 * Checks that an end that cannot read the stored slots changes nothing, with stand-ins for the
 * player and without a server.
 */
@OptIn(NmsUseWithCaution::class)
class TemporaryInventoryEndTest {

    private val service = TemporaryInventoryService(
        server = mockk(),
        dispatchers = mockk(),
        tickThreadGuard = mockk(relaxed = true),
        itemBridge = mockk(),
    )

    @AfterEach
    fun unmockStaticHelpers() {
        unmockkAll()
    }

    @Test
    fun `a damaged slot block leaves the inventory and the entry untouched`() {
        mockkStatic("dev.slne.surf.api.paper.server.impl.inventory.temporary.LooseItemsKt")
        val block = SlotBlock.pack(listOf(byteArrayOf(1)))
        val damaged = StoredSession(
            id = UUID.randomUUID(),
            owner = "ProtectPlugin",
            key = "protect:region_edit",
            selectedSlot = 0,
            slots = SlotBlock(block.size, block.compressed.copyOf(block.compressed.size - 1)),
            state = ByteArray(0),
        )
        val stored = TemporaryInventoryFormat.encode(StoredEntry(listOf(damaged), emptyList()))
        val player = mockk<Player>(relaxed = true)
        val container = mockk<PersistentDataContainer>(relaxed = true)
        val inventory = mockk<PlayerInventory>(relaxed = true)

        every { container.get(any(), PersistentDataType.BYTE_ARRAY) } returns stored
        every { player.persistentDataContainer } returns container
        every { player.inventory } returns inventory

        assertFalse(service.end(player, TemporaryInventoryEndCause.RECOVERED))
        verify(exactly = 0) { container.set(any(), PersistentDataType.BYTE_ARRAY, any()) }
        verify(exactly = 0) { container.remove(any<NamespacedKey>()) }
        verify(exactly = 0) { inventory.setItem(any<Int>(), any()) }
        verify(exactly = 0) { player.takeLooseItemsWithOwnGrid() }
    }
}
