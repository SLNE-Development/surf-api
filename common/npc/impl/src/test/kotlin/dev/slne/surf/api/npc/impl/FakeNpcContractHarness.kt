package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcInteractionType
import dev.slne.surf.api.npc.NpcLocation
import dev.slne.surf.api.npc.SurfNpcs
import dev.slne.surf.api.npc.ViewerNpc
import dev.slne.surf.api.npc.contract.NpcContractHarness
import dev.slne.surf.api.npc.contract.NpcContractPlayer
import dev.slne.surf.api.npc.contract.SeenNpc
import dev.slne.surf.api.npc.impl.body.NpcBodies
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.key.Key
import java.util.*
import kotlin.math.abs

/**
 * The contract harness of the [FakeNpcPlatform].
 *
 * It reports to the shared engine what a platform would, and shows each player what the bodies of
 * the fake would send, with the rotations of [ViewerRotations].
 */
class FakeNpcContractHarness : NpcContractHarness {

    override val eventBus = FakeSurfEventBus()
    override val origin = SPAWN

    private val platform = FakeNpcPlatform()
    private val bodies = NpcBodies(platform)
    private val ownedNpcs = OwnedNpcs(owner = "contract", bodies = bodies)
    private val clickGuard = NpcClickGuard()
    private val interactions = NpcInteractions(eventBus = eventBus, clickGuard = clickGuard)
    private val players = ArrayList<Player>()
    private val turnsByBody = HashMap<FakeNpcBody, BodyTurns>()
    private var tick = 0L

    var isClosed = false
        private set

    override val npcs: SurfNpcs
        get() = ownedNpcs

    init {
        platform.load(origin)
    }

    override fun createItem(type: Key): Any = FakeItem(type.asString())

    override fun newPlayer(): NpcContractPlayer {
        val player = Player()
        players.add(player)

        return player
    }

    override fun runTicks(ticks: Int) {
        repeat(ticks) {
            tick++
            platform.tick(1)

            if (tick % ViewerRotations.PERIOD_TICKS == 0L) {
                turnBodies()
            }
        }
    }

    override fun isLoaded(location: NpcLocation): Boolean = platform.isChunkLoaded(location)

    override fun load(location: NpcLocation) {
        platform.load(location, bodies)
    }

    override fun unload(location: NpcLocation) {
        platform.unload(location)
    }

    override fun reload(location: NpcLocation, ticksUnloaded: Int) {
        unload(location)
        runTicks(ticksUnloaded)
        load(location)
    }

    override fun removeByOthers(npc: SeenNpc) {
        bodyOf(npc).vanish()
    }

    override fun close() {
        ownedNpcs.deleteAll()
        runTicks(ViewerRotations.PERIOD_TICKS)
        players.clear()
        isClosed = true

        check(platform.violations.isEmpty()) {
            "The engine broke the rules of the platform: ${platform.violations}"
        }
    }

    private fun bodyOf(npc: SeenNpc): FakeNpcBody = platform.spawned[npc.entityId - 1]

    private fun turnBodies() {
        for (body in platform.liveBodies) {
            val location = body.shown.location
            val turns = turnsByBody.getOrPut(body) { BodyTurns(location) }
            turns.follow(location)

            for (player in players) {
                turns.turnTowards(player, body)
            }
        }
    }

    /**
     * The rotations that the clients got for one body besides the rotation of the NPC.
     */
    private class BodyTurns(private var ownLocation: NpcLocation) {

        private val rotations = ViewerRotations()
        private val sent = HashMap<UUID, NpcRotation>()

        fun sentTo(playerUuid: UUID): NpcRotation? = sent[playerUuid]

        /**
         * A new rotation of the NPC reaches every client and replaces what it got before.
         */
        fun follow(location: NpcLocation) {
            if (location.isSameRotation(ownLocation)) return

            ownLocation = location
            sent.clear()
            rotations.markAllStale()
        }

        fun turnTowards(player: Player, body: FakeNpcBody) {
            val eyes = player.location
            if (eyes == null || !player.sees(body)) {
                forget(player.uuid)
                return
            }

            val npc = body.shown.location
            val rotation = rotations.rotationToSend(
                playerUuid = player.uuid,
                state = body.shown,
                offsetX = eyes.x - npc.x,
                offsetY = eyes.y + EYE_HEIGHT - (npc.y + EYE_HEIGHT * body.shown.scale),
                offsetZ = eyes.z - npc.z,
            ) ?: return

            sent[player.uuid] = rotation
        }

        private fun forget(playerUuid: UUID) {
            rotations.forget(playerUuid)
            sent.remove(playerUuid)
        }
    }

    private inner class Player : NpcContractPlayer {

        override val uuid: UUID = UUID.randomUUID()
        override val strayNameTags = 0

        var location: NpcLocation? = null
            private set

        override var itemUses = 0
            private set

        private val heldItems = EnumMap<NpcHand, Key>(NpcHand::class.java)

        override val seenNpcs: List<SeenNpc>
            get() {
                return platform.liveBodies
                    .filter(::sees)
                    .map(::seen)
            }

        fun sees(body: FakeNpcBody): Boolean {
            val eyes = location ?: return false
            val shown = body.shown.location

            return (body.npc !is ViewerNpc || uuid in body.shown.viewers) &&
                shown.worldKey == eyes.worldKey &&
                abs(shown.x - eyes.x) <= VIEW_DISTANCE &&
                abs(shown.z - eyes.z) <= VIEW_DISTANCE
        }

        override fun join(location: NpcLocation) {
            this.location = location
        }

        override fun quit() {
            location = null
            clickGuard.forget(uuid)
        }

        override fun teleport(location: NpcLocation) {
            this.location = location
        }

        override fun hold(hand: NpcHand, type: Key) {
            heldItems[hand] = type
        }

        override fun useItem(hand: NpcHand) {
            actWith(hand, NpcInteractionType.RIGHT_CLICK)
        }

        override fun click(npc: SeenNpc, type: NpcInteractionType) {
            val body = bodyOf(npc)
            if (body.isRemoved || body.isGone) return

            when (type) {
                NpcInteractionType.LEFT_CLICK -> {
                    report(body, NpcHand.MAIN_HAND, type)
                    actWith(NpcHand.MAIN_HAND, type)
                }

                NpcInteractionType.RIGHT_CLICK -> for (hand in NpcHand.entries) {
                    report(body, hand, type)

                    if (hand in heldItems) {
                        useItem(hand)
                    }
                }
            }
        }

        private fun report(body: FakeNpcBody, hand: NpcHand, type: NpcInteractionType) {
            val click = NpcClick(playerUuid = uuid, hand = hand, type = type)

            interactions.click(body.npc, click, Audience.empty(), tick)
        }

        /**
         * An interaction with the held item, which the click guard may cancel.
         */
        private fun actWith(hand: NpcHand, type: NpcInteractionType) {
            val interaction = NpcClick(playerUuid = uuid, hand = hand, type = type)

            if (!clickGuard.catches(interaction, tick) && hand in heldItems) {
                itemUses++
            }
        }

        private fun seen(body: FakeNpcBody): SeenNpc {
            val state = body.shown
            val rotation = turnsByBody[body]?.sentTo(uuid)
            val location = if (rotation == null) {
                state.location
            } else {
                state.location.copy(yaw = rotation.yaw, pitch = rotation.pitch)
            }

            return SeenNpc(
                entityId = platform.spawned.indexOf(body) + 1,
                location = location,
                nameTag = state.nameTag,
                hasNameTagBackground = state.nameTag != null && state.hasNameTagBackground,
                skin = state.skin,
                hiddenSkinParts = state.hiddenSkinParts,
                pose = state.pose,
                scale = state.scale,
                equipment = state.equipment.mapValues { (_, item) ->
                    Key.key((item as FakeItem).type)
                },
                animations = body.animations.toList(),
            )
        }
    }

    private companion object {
        const val EYE_HEIGHT = 1.62
        const val VIEW_DISTANCE = 64.0
    }
}
