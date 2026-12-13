package dev.slne.surf.api.minestom.server.npc

import dev.slne.surf.api.minestom.npc.MannequinInteraction
import dev.slne.surf.api.minestom.npc.MannequinInteractionType
import dev.slne.surf.api.minestom.npc.MannequinNpcFactory
import dev.slne.surf.api.minestom.npc.mannequinNpc
import net.kyori.adventure.text.Component
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.*
import net.minestom.server.entity.metadata.avatar.MannequinMeta
import net.minestom.server.entity.metadata.display.TextDisplayMeta
import net.minestom.server.event.player.PlayerEntityInteractEvent
import net.minestom.server.instance.Instance
import net.minestom.server.item.ItemStack
import net.minestom.server.item.Material
import net.minestom.server.network.player.ResolvableProfile
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import net.minestom.testing.TestConnection
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

@EnvTest
class MannequinNpcTest {

    @Test
    fun `mannequin npc spawns with skin, immovable meta and hologram`(env: Env) {
        env.attachNpcs()

        val instance = env.createFlatInstance()
        instance.loadChunk(0, 0).join()

        val npc = mannequinNpc("test", instance, Pos(0.5, 42.0, 0.5)) {
            hologram = Component.text("Test NPC")
            profile = ResolvableProfile(PlayerSkin("textures", "signature"))
            scale = 1.5
            description = Component.empty()
        }

        assertEquals(EntityType.MANNEQUIN, npc.entity.entityType)
        assertSame(instance, npc.entity.instance)
        assertEquals(npc.entity.uuid, npc.id)

        val meta = npc.entity.entityMeta as MannequinMeta
        assertTrue(meta.isImmovable)
        assertNotNull(meta.profile)
        assertEquals(Component.empty(), meta.description)

        env.awaitHologram(instance)
        assertEquals(Component.text("Test NPC"), hologramText(instance))
    }

    @Test
    fun `mannequin npc places the hologram at the configured offset`(env: Env) {
        env.attachNpcs()

        val instance = env.createFlatInstance()
        instance.loadChunk(0, 0).join()

        mannequinNpc("offset", instance, Pos(0.5, 42.0, 0.5)) {
            hologram = Component.text("Offset NPC")
            hologramOffset = Vec(0.0, 3.0, 0.0)
        }

        env.awaitHologram(instance)
        assertEquals(45.0, holograms(instance).single().position.y())
    }

    @Test
    fun `mannequin npc updates its hologram text`(env: Env) {
        env.attachNpcs()

        val instance = env.createFlatInstance()
        instance.loadChunk(0, 0).join()

        val npc = mannequinNpc("update", instance, Pos(0.5, 42.0, 0.5)) {
            hologram = Component.text("Before")
        }
        env.awaitHologram(instance)

        npc.updateHologram(Component.text("After"))

        assertEquals(Component.text("After"), hologramText(instance))
    }

    @Test
    fun `mannequin npc keeps the equipment it was built with and accepts changes`(env: Env) {
        env.attachNpcs()

        val instance = env.createFlatInstance()
        instance.loadChunk(0, 0).join()

        val compass = ItemStack.of(Material.COMPASS)
        val npc = mannequinNpc("equipped", instance, Pos(0.5, 42.0, 0.5)) {
            setEquipment(EquipmentSlot.MAIN_HAND, compass)
        }

        assertEquals(compass, npc.getEquipment(EquipmentSlot.MAIN_HAND))
        assertEquals(ItemStack.AIR, npc.getEquipment(EquipmentSlot.HELMET))

        val helmet = ItemStack.of(Material.IRON_HELMET)
        npc.setEquipment(EquipmentSlot.HELMET, helmet)

        assertEquals(helmet, npc.getEquipment(EquipmentSlot.HELMET))
    }

    @Test
    fun `mannequin npc receives interactions through the npc listener`(env: Env) {
        env.attachNpcs()

        val instance = env.createFlatInstance()
        instance.loadChunk(0, 0).join()

        val interacted = AtomicReference<MannequinInteraction>()
        val npc = mannequinNpc("test", instance, Pos(0.5, 42.0, 0.5)) {
            onInteract { interaction -> interacted.set(interaction) }
        }

        val player = connect(env.createConnection(), instance)
        env.process().eventHandler().call(
            PlayerEntityInteractEvent(player, npc.entity, PlayerHand.MAIN, Vec.ZERO),
        )

        val interaction = interacted.get()
        assertSame(npc, interaction.npc)
        assertEquals(player.uuid, interaction.player.uuid)
        assertEquals(PlayerHand.MAIN, interaction.hand)
        assertEquals(MannequinInteractionType.RIGHT_CLICK, interaction.type)
    }

    @Test
    fun `mannequin npc attaches a single hologram when its chunk loads late`(env: Env) {
        env.attachNpcs()

        val instance = env.createFlatInstance()
        val failures = CopyOnWriteArrayList<Throwable>()
        env.process().exception().setExceptionHandler { failures += it }

        val npc = mannequinNpc("late", instance, Pos(500.5, 42.0, 500.5)) {
            hologram = Component.text("Late NPC")
        }

        env.awaitHologram(instance)

        val displays = holograms(instance)
        assertEquals(1, displays.size, "expected exactly one hologram, got $displays")
        assertTrue(npc.entity in instance.entities, "the npc itself was not registered")
        assertTrue(failures.isEmpty(), "spawning logged exceptions: $failures")
    }

    @Test
    fun `removing a mannequin npc removes its entity and its hologram`(env: Env) {
        env.attachNpcs()

        val instance = env.createFlatInstance()
        instance.loadChunk(0, 0).join()

        val npc = mannequinNpc("removed", instance, Pos(0.5, 42.0, 0.5)) {
            hologram = Component.text("Removed NPC")
        }
        env.awaitHologram(instance)

        npc.remove()

        assertTrue(npc.entity.isRemoved, "the npc entity is still alive")
        assertTrue(holograms(instance).isEmpty(), "the hologram outlived the npc")
    }

    @Test
    fun `spawning fails with a clear message when the npc feature is not installed`(env: Env) {
        env.attachNpcs()
        MannequinNpcFactory.installProvider(null)

        val instance = env.createFlatInstance()
        val failure = assertThrows(IllegalStateException::class.java) {
            mannequinNpc("missing", instance, Pos(0.5, 42.0, 0.5)) {}
        }

        assertTrue(failure.message.orEmpty().contains("withNpcLib"), failure.message)
    }

    private fun holograms(instance: Instance): List<Entity> {
        return instance.entities.filter { entity -> entity.entityType == EntityType.TEXT_DISPLAY }
    }

    private fun hologramText(instance: Instance): Component {
        val hologram = holograms(instance).single()

        return (hologram.entityMeta as TextDisplayMeta).text
    }

    private fun Env.awaitHologram(instance: Instance) {
        assertTrue(
            tickWhile({ holograms(instance).isEmpty() }, Duration.ofSeconds(5)),
            "the hologram was never spawned",
        )
    }

    /**
     * Attaches the process-wide NPC node of [NpcFeature] to this test's event handler and installs
     * the NPC factory, so that no test depends on which test initialized StomNPCs first.
     */
    private fun Env.attachNpcs() = NpcFeature.attach(process().eventHandler())

    private fun connect(connection: TestConnection, instance: Instance): Player {
        val player = CompletableFuture<Player>()
        Thread.startVirtualThread {
            runCatching { connection.connect(instance, Pos.ZERO) }
                .onSuccess(player::complete)
                .onFailure(player::completeExceptionally)
        }

        return player.join()
    }
}
