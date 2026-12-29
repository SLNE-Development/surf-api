package dev.slne.surf.api.paper.scenario.test

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import org.cloudburstmc.math.vector.Vector3d
import org.geysermc.mcprotocollib.network.packet.Packet
import org.geysermc.mcprotocollib.protocol.data.game.entity.EquipmentSlot
import org.geysermc.mcprotocollib.protocol.data.game.entity.attribute.Attribute
import org.geysermc.mcprotocollib.protocol.data.game.entity.attribute.AttributeType
import org.geysermc.mcprotocollib.protocol.data.game.entity.attribute.ModifierOperation
import org.geysermc.mcprotocollib.protocol.data.game.entity.metadata.EntityMetadata
import org.geysermc.mcprotocollib.protocol.data.game.entity.metadata.Equipment
import org.geysermc.mcprotocollib.protocol.data.game.entity.metadata.Pose
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.Hand
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.ResolvableProfile
import org.geysermc.mcprotocollib.protocol.data.game.entity.type.EntityType
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundBundlePacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundLoginPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundRespawnPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.*
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.player.ClientboundPlayerPositionPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundForgetLevelChunkPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundLevelChunkWithLightPacket
import java.util.*
import kotlin.math.abs
import kotlin.math.floor

/**
 * The entities and chunks that a vanilla client would hold after the packets a bot received, as far
 * as NPCs need them.
 *
 * A server leaves a value out of a spawn when it is the default of the entity, so every value
 * starts at the default of the vanilla client. A mannequin shows all skin layers until the server
 * says otherwise, and a passenger list only holds entities the client already knows.
 *
 * Thread-safe.
 */
internal class ClientWorld {

    private val entities = HashMap<Int, ClientEntity>()
    private val chunks = HashSet<Pair<Int, Int>>()
    private var worldName = ""
    private var position: Vector3d = Vector3d.ZERO

    /**
     * The yaw of the bot's own player, as the server last set it.
     */
    @get:Synchronized
    var yaw = 0f
        private set

    /**
     * The pitch of the bot's own player, as the server last set it.
     */
    @get:Synchronized
    var pitch = 0f
        private set

    @Synchronized
    fun receive(packet: Packet) {
        when (packet) {
            is ClientboundBundlePacket -> {
                for (bundled in packet.packets) {
                    receive(bundled)
                }
            }

            is ClientboundLoginPacket -> enter(packet.commonPlayerSpawnInfo.worldName)
            is ClientboundRespawnPacket -> enter(packet.commonPlayerSpawnInfo.worldName)
            is ClientboundPlayerPositionPacket -> {
                position = packet.position
                yaw = packet.yRot
                pitch = packet.xRot
            }

            is ClientboundLevelChunkWithLightPacket -> chunks.add(packet.x to packet.z)
            is ClientboundForgetLevelChunkPacket -> chunks.remove(packet.x to packet.z)
            is ClientboundAddEntityPacket -> add(packet)
            is ClientboundRemoveEntitiesPacket -> remove(packet.entityIds)
            else -> change(packet)
        }
    }

    /**
     * Whether the bot stands at the position and has its chunk and the eight around it.
     */
    @Synchronized
    fun isAt(x: Double, y: Double, z: Double): Boolean {
        val isThere = abs(position.x - x) < TOLERANCE &&
            abs(position.y - y) < TOLERANCE &&
            abs(position.z - z) < TOLERANCE
        if (!isThere) return false

        val chunkX = floor(x).toInt() shr 4
        val chunkZ = floor(z).toInt() shr 4

        return (-1..1).all { dx ->
            (-1..1).all { dz -> (chunkX + dx) to (chunkZ + dz) in chunks }
        }
    }

    /**
     * The mannequins the client shows, and how many text displays ride none of them.
     */
    @Synchronized
    fun npcs(): NpcView {
        val mannequins = entities.values.filter { it.type == EntityType.MANNEQUIN }
        val passengers = mannequins.flatMapTo(HashSet()) { it.passengers }
        val strayNameTags = entities.values.count { entity ->
            entity.type == EntityType.TEXT_DISPLAY && entity.id !in passengers
        }

        return NpcView(mannequins.map(::seen), strayNameTags)
    }

    private fun enter(world: Key) {
        val name = world.asString()
        if (name != worldName) {
            entities.clear()
            chunks.clear()
        }

        worldName = name
    }

    private fun add(packet: ClientboundAddEntityPacket) {
        val entity = ClientEntity(packet.entityId, packet.type)
        entity.position = Vector3d.from(packet.x, packet.y, packet.z)
        entity.headYaw = packet.headYaw
        entity.pitch = packet.pitch
        entities[packet.entityId] = entity
    }

    private fun remove(entityIds: IntArray) {
        for (entityId in entityIds) {
            entities.remove(entityId)
        }
        for (entity in entities.values) {
            entity.passengers = entity.passengers.filter { it in entities }
        }
    }

    private fun change(packet: Packet) {
        when (packet) {
            is ClientboundSetEntityDataPacket -> entities[packet.entityId]?.write(packet.metadata)
            is ClientboundSetPassengersPacket -> {
                val passengers = packet.passengerIds.filter { it in entities }
                entities[packet.entityId]?.passengers = passengers
            }

            is ClientboundSetEquipmentPacket -> entities[packet.entityId]?.equip(packet.equipment)
            is ClientboundUpdateAttributesPacket -> {
                val scale = packet.attributes.firstOrNull { it.type == AttributeType.Builtin.SCALE }
                if (scale != null) {
                    entities[packet.entityId]?.scale = valueOf(scale)
                }
            }

            is ClientboundSwingAnimationPacket -> {
                val animation = if (packet.hand == Hand.MAIN_HAND) {
                    "SWING_MAIN_HAND"
                } else {
                    "SWING_OFF_HAND"
                }
                entities[packet.entityId]?.animations?.add(animation)
            }

            is ClientboundHurtAnimationPacket -> entities[packet.id]?.animations?.add("HURT")
            else -> move(packet)
        }
    }

    /**
     * Applies a movement or rotation. A position sync and a teleport turn the body and the pitch,
     * not the head.
     */
    private fun move(packet: Packet) {
        when (packet) {
            is ClientboundRotateHeadPacket -> entities[packet.entityId]?.headYaw = packet.headYaw
            is ClientboundMoveEntityRotPacket -> entities[packet.entityId]?.pitch = packet.pitch
            is ClientboundMoveEntityPosPacket -> {
                entities[packet.entityId]?.moveBy(packet.moveX, packet.moveY, packet.moveZ)
            }

            is ClientboundMoveEntityPosRotPacket -> {
                val entity = entities[packet.entityId]
                entity?.moveBy(packet.moveX, packet.moveY, packet.moveZ)
                entity?.pitch = packet.pitch
            }

            is ClientboundEntityPositionSyncPacket -> {
                val end = packet.endPosition ?: packet.steps!!.last().position
                entities[packet.id]?.moveTo(end, packet.xRot)
            }

            is ClientboundTeleportEntityPacket -> {
                entities[packet.id]?.moveTo(packet.position, packet.xRot)
            }
        }
    }

    private fun valueOf(attribute: Attribute): Double {
        fun amounts(operation: ModifierOperation): List<Double> {
            return attribute.modifiers.filter { it.operation == operation }.map { it.amount }
        }

        val added = attribute.value + amounts(ModifierOperation.ADD).sum()
        val multiplied = added + added * amounts(ModifierOperation.ADD_MULTIPLIED_BASE).sum()

        return amounts(ModifierOperation.ADD_MULTIPLIED_TOTAL)
            .fold(multiplied) { value, amount -> value * (1 + amount) }
    }

    private fun seen(mannequin: ClientEntity): SeenMannequin {
        val nameTag = mannequin.passengers
            .mapNotNull(entities::get)
            .firstOrNull { it.type == EntityType.TEXT_DISPLAY }
        val profile = mannequin.data[PROFILE] as ResolvableProfile?
        val textures = profile?.profile?.properties?.firstOrNull { it.name == "textures" }

        return SeenMannequin(
            entityId = mannequin.id,
            worldName = worldName,
            position = mannequin.position,
            headYaw = mannequin.headYaw,
            pitch = mannequin.pitch,
            nameTag = nameTag?.data?.get(TEXT) as Component?,
            hasNameTagBackground = nameTag != null && hasBackground(nameTag),
            textures = textures?.value.orEmpty(),
            signature = textures?.signature.orEmpty(),
            shownSkinParts = (mannequin.data[SKIN_PARTS] as Byte? ?: ALL_SKIN_PARTS).toInt(),
            pose = mannequin.data[POSE] as Pose? ?: Pose.STANDING,
            scale = mannequin.scale,
            equipment = EnumMap<EquipmentSlot, Int>(EquipmentSlot::class.java)
                .apply { putAll(mannequin.equipment) },
            animations = mannequin.animations.toList(),
        )
    }

    private fun hasBackground(nameTag: ClientEntity): Boolean {
        val flags = (nameTag.data[STYLE_FLAGS] as Byte? ?: 0).toInt()
        val color = nameTag.data[BACKGROUND_COLOR] as Int? ?: DEFAULT_BACKGROUND_COLOR

        return flags and DEFAULT_BACKGROUND_FLAG != 0 || color ushr ALPHA_SHIFT != 0
    }

    private class ClientEntity(val id: Int, val type: EntityType) {
        var position: Vector3d = Vector3d.ZERO
        var headYaw = 0f
        var pitch = 0f
        var passengers: List<Int> = emptyList()
        var scale = 1.0
        val data = HashMap<Int, Any?>()
        val equipment = EnumMap<EquipmentSlot, Int>(EquipmentSlot::class.java)
        val animations = ArrayList<String>()

        fun write(metadata: Array<EntityMetadata<*, *>>) {
            for (value in metadata) {
                data[value.id] = value.value
            }
        }

        fun equip(changes: Array<Equipment>) {
            for (change in changes) {
                val item = change.item
                if (item == null || item.amount <= 0) {
                    equipment.remove(change.slot)
                } else {
                    equipment[change.slot] = item.id
                }
            }
        }

        fun moveBy(x: Double, y: Double, z: Double) {
            position = position.add(x, y, z)
        }

        fun moveTo(target: Vector3d, newPitch: Float) {
            position = target
            pitch = newPitch
        }
    }

    private companion object {
        const val TOLERANCE = 0.01

        /*
         * The indices of the entity data of 26.3, in the order in which the classes define it.
         */
        const val POSE = 6
        const val SKIN_PARTS = 16
        const val PROFILE = 17
        const val TEXT = 23
        const val BACKGROUND_COLOR = 25
        const val STYLE_FLAGS = 27

        const val ALL_SKIN_PARTS: Byte = 0x7F
        const val DEFAULT_BACKGROUND_COLOR = 0x40000000
        const val DEFAULT_BACKGROUND_FLAG = 4
        const val ALPHA_SHIFT = 24
    }
}

/**
 * The NPC bodies a client shows.
 *
 * @property strayNameTags the text displays that ride no mannequin
 */
internal data class NpcView(val mannequins: List<SeenMannequin>, val strayNameTags: Int)

/**
 * One mannequin as a client shows it, with the text display that rides it.
 *
 * @property shownSkinParts the bits of the shown skin layers
 * @property textures the Base64 textures of the skin, empty for the default skin
 * @property equipment the network id of the item by slot
 */
internal data class SeenMannequin(
    val entityId: Int,
    val worldName: String,
    val position: Vector3d,
    val headYaw: Float,
    val pitch: Float,
    val nameTag: Component?,
    val hasNameTagBackground: Boolean,
    val textures: String,
    val signature: String,
    val shownSkinParts: Int,
    val pose: Pose,
    val scale: Double,
    val equipment: Map<EquipmentSlot, Int>,
    val animations: List<String>,
)
