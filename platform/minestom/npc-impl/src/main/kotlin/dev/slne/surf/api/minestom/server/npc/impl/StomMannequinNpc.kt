package dev.slne.surf.api.minestom.server.npc.impl

import codes.bed.minestom.npc.StomNPCs
import codes.bed.minestom.npc.api.NameDisplayMode
import codes.bed.minestom.npc.api.NpcKind
import codes.bed.minestom.npc.display.TextDisplayController
import codes.bed.minestom.npc.types.AbstractNpcEntity
import dev.slne.surf.api.minestom.extension.editEntityMeta
import dev.slne.surf.api.minestom.npc.MannequinNpc
import dev.slne.surf.api.minestom.npc.MannequinNpcSettings
import net.kyori.adventure.text.Component
import net.minestom.server.entity.EntityType
import net.minestom.server.entity.EquipmentSlot
import net.minestom.server.entity.Player
import net.minestom.server.entity.attribute.Attribute
import net.minestom.server.entity.metadata.avatar.MannequinMeta
import net.minestom.server.entity.metadata.display.TextDisplayMeta
import net.minestom.server.inventory.EquipmentHandler
import net.minestom.server.item.ItemStack
import net.minestom.server.network.packet.server.play.EntityAttributesPacket
import java.util.*

/**
 * The [MannequinNpc] backed by a StomNPCs mannequin entity.
 */
internal class StomMannequinNpc(
    settings: MannequinNpcSettings,
) : AbstractNpcEntity(EntityType.MANNEQUIN), EquipmentHandler, MannequinNpc {

    private val name = settings.name
    private val scale = settings.scale
    private val equippedItems = EnumMap<EquipmentSlot, ItemStack>(EquipmentSlot::class.java)

    init {
        equippedItems.putAll(settings.equipment)
        val profile = settings.profile
        editEntityMeta<MannequinMeta> { meta ->
            if (profile != null) {
                meta.profile = profile
            }
            meta.isImmovable = true
            meta.description = settings.description
            meta.displayedSkinParts = ALL_SKIN_PARTS
        }
        setNoGravity(true)
        nameDisplayMode = NameDisplayMode.GLOBAL_HOLOGRAM
        textDisplayController = TextDisplayController(settings.hologram, settings.hologramOffset)
    }

    override val id: UUID get() = uuid

    override val kind: NpcKind get() = NpcKind.MANNEQUIN

    override val displayName: String get() = name

    override fun spawn() {
        StomNPCs.manager().register(this)

        val instance = instance ?: return

        scheduler().scheduleNextTick {
            textDisplayController?.attachTo(this, instance)
            textDisplayController?.getEntity()?.editEntityMeta<TextDisplayMeta> { meta ->
                meta.isShadow = true
                meta.backgroundColor = 0x000000
            }
        }
    }

    override fun updateHologram(hologram: Component) {
        textDisplayController?.updateText(hologram)
    }

    @Suppress("UnstableApiUsage")
    override fun updateNewViewer(player: Player) {
        super.updateNewViewer(player)

        val equipmentsPacket = getEquipmentsPacket()
        if (equipmentsPacket != null) {
            player.sendPacket(equipmentsPacket)
        }

        if (scale != 1.0) {
            player.sendPacket(
                EntityAttributesPacket(
                    entityId,
                    listOf(EntityAttributesPacket.Property(Attribute.SCALE, scale, emptyList())),
                ),
            )
        }
    }

    override fun getEquipment(slot: EquipmentSlot): ItemStack {
        return equippedItems[slot] ?: ItemStack.AIR
    }

    override fun setEquipment(slot: EquipmentSlot, item: ItemStack) {
        equippedItems[slot] = item

        syncEquipment(slot)
    }

    private companion object {
        const val ALL_SKIN_PARTS: Byte = 0x7F
    }
}
