package dev.slne.surf.api.paper.server.impl.inventory.temporary

import dev.slne.surf.api.paper.inventory.insertion.ItemInsertionPlan
import dev.slne.surf.api.paper.inventory.insertion.ItemInsertionResult
import dev.slne.surf.api.paper.inventory.insertion.planInsertion
import dev.slne.surf.api.paper.inventory.temporary.TemporaryInventoryBeginResult
import dev.slne.surf.api.paper.inventory.temporary.TemporaryInventoryBeginResult.Unavailable.Reason
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsItemBridge
import io.mockk.*
import net.kyori.adventure.key.Key
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.PlayerInventory
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * Checks that every refusal of a begin reports its own result or reason, with stand-ins for the
 * player, the plugin and the loose item helpers and without a server.
 */
@OptIn(NmsUseWithCaution::class)
class TemporaryInventoryBeginRefusalTest {

    private val itemBridge = mockk<SurfPaperNmsItemBridge>()
    private val service = TemporaryInventoryService(
        server = mockk(),
        dispatchers = mockk(),
        tickThreadGuard = mockk(),
        itemBridge = itemBridge,
    )
    private val key = Key.key("test", "session")
    private val playerUuid = UUID.randomUUID()

    @BeforeEach
    fun mockStaticHelpers() {
        mockkStatic(
            "dev.slne.surf.api.paper.server.impl.inventory.temporary.LooseItemsKt",
            "dev.slne.surf.api.paper.inventory.insertion.ItemInsertionPlanKt",
        )
    }

    @AfterEach
    fun unmockStaticHelpers() {
        unmockkAll()
    }

    @Test
    fun `a dead player is refused as unavailable`() {
        val result = begin(player(isDead = true), plugin())

        assertUnavailable(Reason.PLAYER_UNAVAILABLE, result)
    }

    @Test
    fun `a disconnected player is refused as unavailable`() {
        val result = begin(player(isConnected = false), plugin())

        assertUnavailable(Reason.PLAYER_UNAVAILABLE, result)
    }

    @Test
    fun `a player no longer in the world is refused as unavailable`() {
        val result = begin(player(isValid = false), plugin())

        assertUnavailable(Reason.PLAYER_UNAVAILABLE, result)
    }

    @Test
    fun `a disabled plugin is refused as owner disabled`() {
        val result = begin(player(), plugin(isEnabled = false))

        assertUnavailable(Reason.OWNER_DISABLED, result)
    }

    @Test
    fun `a plugin whose disable has begun is refused as owner disabled`() {
        service.closeAdmission(OWNER)

        val result = begin(player(), plugin())

        assertUnavailable(Reason.OWNER_DISABLED, result)
    }

    @Test
    fun `an entry in an unknown format version is refused as unreadable`() {
        val unknownVersion = byteArrayOf(0, 0, 0, (TemporaryInventoryFormat.VERSION + 1).toByte())

        val result = begin(player(storedBytes = unknownVersion), plugin())

        assertUnavailable(Reason.UNREADABLE_PLAYER_DATA, result)
    }

    @Test
    fun `a malformed entry is refused as unreadable`() {
        val result = begin(player(storedBytes = byteArrayOf(0)), plugin())

        assertUnavailable(Reason.UNREADABLE_PLAYER_DATA, result)
    }

    @Test
    fun `a view that stays open after the close is refused as staying open`() {
        val result = begin(player(isViewingOwnInventory = false), plugin())

        assertUnavailable(Reason.VIEW_STAYS_OPEN, result)
    }

    @Test
    fun `loose items of the open view that do not fit are refused before the view closes`() {
        val player = player()
        every { player.looseItems() } returns listOf(mockk())
        everythingLeavesLeftover(player)

        val result = begin(player, plugin())

        assertEquals(TemporaryInventoryBeginResult.LooseItemsDoNotFit, result)
        verify(exactly = 0) { player.closeInventory(any()) }
    }

    @Test
    fun `loose items of the hidden grid that do not fit are refused after the view closes`() {
        val player = player()
        every { player.looseItems() } returnsMany listOf(emptyList(), listOf(mockk()))
        everythingLeavesLeftover(player)

        val result = begin(player, plugin())

        assertEquals(TemporaryInventoryBeginResult.LooseItemsDoNotFit, result)
        verify(exactly = 1) { player.closeInventory(any()) }
    }

    @Test
    fun `an item that cannot be serialized is refused before the inventory changes`() {
        val player = player()
        val container = player.persistentDataContainer
        val inventory = mockk<PlayerInventory>(relaxed = true)
        val item = mockk<ItemStack>()

        every { player.inventory } returns inventory
        every { inventory.size } returns 3
        every { inventory.getItem(any<Int>()) } returns null
        every { inventory.getItem(1) } returns item
        every { item.isEmpty } returns false
        every { item.clone() } returns item
        every { itemBridge.serializeAsUncompressedNbt(item) } throws IllegalStateException("broken")

        val result = begin(player, plugin())

        assertEquals(1, assertIs<TemporaryInventoryBeginResult.Unstorable>(result).slot)
        verify(exactly = 0) { inventory.clear() }
        verify(exactly = 0) { container.set(any(), PersistentDataType.BYTE_ARRAY, any()) }
    }

    @Test
    fun `a player without a refusal starts a session`() {
        val result = begin(player(), plugin())

        assertIs<TemporaryInventoryBeginResult.Started>(result)
        val active = assertNotNull(service.activeSession(playerUuid))

        assertSame(result.session, active)
    }

    private fun begin(player: Player, plugin: Plugin): TemporaryInventoryBeginResult {
        return service.beginNow(player, plugin, key) { _, _ -> }
    }

    private fun assertUnavailable(expected: Reason, result: TemporaryInventoryBeginResult) {
        val unavailable = assertIs<TemporaryInventoryBeginResult.Unavailable>(result)

        assertEquals(expected, unavailable.reason)
    }

    private fun everythingLeavesLeftover(player: Player) {
        val insertion = mockk<ItemInsertionResult>()
        val plan = mockk<ItemInsertionPlan>()

        every { insertion.leftover } returns 1
        every { plan.commit(any()) } returns insertion
        every { player.planInsertion(any<Collection<ItemStack>>(), any()) } returns plan
    }

    private fun plugin(isEnabled: Boolean = true): Plugin {
        val plugin = mockk<Plugin>(relaxed = true)

        every { plugin.name } returns OWNER
        every { plugin.isEnabled } returns isEnabled

        return plugin
    }

    private fun player(
        isDead: Boolean = false,
        isConnected: Boolean = true,
        isValid: Boolean = true,
        storedBytes: ByteArray? = null,
        isViewingOwnInventory: Boolean = true,
    ): Player {
        val player = mockk<Player>(relaxed = true)
        val container = mockk<PersistentDataContainer>(relaxed = true)

        every { container.get(any(), PersistentDataType.BYTE_ARRAY) } returns storedBytes
        every { player.uniqueId } returns playerUuid
        every { player.isDead } returns isDead
        every { player.isConnected } returns isConnected
        every { player.isValid } returns isValid
        every { player.persistentDataContainer } returns container
        every { player.inventory } returns mockk(relaxed = true)
        every { player.looseItems() } returns emptyList()
        every { player.isViewingOwnInventory() } returns isViewingOwnInventory

        return player
    }

    private companion object {
        const val OWNER = "OwnerPlugin"
    }
}
