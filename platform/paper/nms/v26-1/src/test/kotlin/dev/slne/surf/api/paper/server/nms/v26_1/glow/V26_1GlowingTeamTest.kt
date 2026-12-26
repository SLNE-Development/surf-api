package dev.slne.surf.api.paper.server.nms.v26_1.glow

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.common.PacketHandlerDiscovery
import dev.slne.surf.api.paper.nms.common.PacketHandlerRegistry
import dev.slne.surf.api.paper.server.nms.v26_1.bridges.V26_1SurfPaperNmsGlowingBridgeImpl
import dev.slne.surf.api.paper.server.nms.v26_1.bridges.allocate
import dev.slne.surf.api.paper.server.nms.v26_1.bridges.packets.V26_1PacketOperationImpl
import dev.slne.surf.api.paper.server.nms.v26_1.bridges.setField
import dev.slne.surf.api.paper.server.nms.v26_1.glow.entity.EntityPlayerData
import dev.slne.surf.api.paper.server.nms.v26_1.glow.entity.V26_1EntityGlowingData
import dev.slne.surf.api.paper.server.nms.v26_1.listener.packets.V26_1PacketRegistry
import dev.slne.surf.api.paper.server.nms.v26_1.listener.packets.rawPacketDirectionOf
import dev.slne.surf.api.paper.server.nms.v26_1.packet.listener.V26_1GlowingPacketListener
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import net.minecraft.ChatFormatting
import net.minecraft.SharedConstants
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket
import net.minecraft.server.Bootstrap
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.ServerGamePacketListenerImpl
import net.minecraft.world.scores.Scoreboard
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.plugin.Plugin
import java.util.*
import kotlin.test.*

/**
 * The team packets of the glow records keep the teams of a viewer's client consistent with the
 * glows that the viewer was given, also when other teams take the glowing entries.
 */
@OptIn(NmsUseWithCaution::class)
@Suppress("ClassName")
class V26_1GlowingTeamTest {

    private val teamRegistry = V26_1TeamRegistry()
    private val glowingBridge = V26_1SurfPaperNmsGlowingBridgeImpl()
    private val glowingApi = V26_1SurfGlowingApiImpl(glowingBridge, teamRegistry, mockk<Plugin>())
    private val packetHandlers = PacketHandlerRegistry(V26_1PacketRegistry())
    private val viewerUuid = UUID.randomUUID()
    private lateinit var playerData: EntityPlayerData
    private lateinit var client: TeamClient

    @BeforeTest
    fun connectViewer() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
        mockkObject(PacketOperation.Companion)
        every { PacketOperation.start() } answers { V26_1PacketOperationImpl.empty() }
        PacketHandlerDiscovery(packetHandlers, ::rawPacketDirectionOf).register(
            Any(),
            V26_1GlowingPacketListener(glowingApi, glowingBridge, teamRegistry),
        )
        connect()
    }

    @AfterTest
    fun restorePacketOperations() {
        unmockkObject(PacketOperation.Companion)
    }

    @Test
    fun `every entity of a color leaves the team when its glow is removed`() {
        val first = glow(FIRST_ID, "first", ChatFormatting.RED)
        val second = glow(SECOND_ID, "second", ChatFormatting.RED)

        unglow(first)
        unglow(second)

        assertNull(client.teamOf("first"))
        assertNull(client.teamOf("second"))
    }

    @Test
    fun `an entity that changes its color leaves only the new team`() {
        val first = glow(FIRST_ID, "first", ChatFormatting.RED)
        val second = glow(SECOND_ID, "second", ChatFormatting.RED)
        recolor(first, ChatFormatting.BLUE)

        assertEquals(teamIdOf(ChatFormatting.BLUE), client.teamOf("first"))

        unglow(first)
        unglow(second)

        assertNull(client.teamOf("first"))
        assertNull(client.teamOf("second"))
    }

    @Test
    fun `a viewer is sent the team of a color once`() {
        val first = glow(FIRST_ID, "first", ChatFormatting.RED)
        unglow(first)

        glow(SECOND_ID, "second", ChatFormatting.RED)

        assertEquals(listOf(teamIdOf(ChatFormatting.RED)), client.createdTeams)
        assertEquals(teamIdOf(ChatFormatting.RED), client.teamOf("second"))
    }

    @Test
    fun `a viewer who rejoins is sent the team again`() {
        glow(FIRST_ID, "first", ChatFormatting.RED)
        glowingApi.removeAllGlowingOnQuit(client.player)
        connect()

        glow(FIRST_ID, "first", ChatFormatting.RED)

        assertEquals(teamIdOf(ChatFormatting.RED), client.teamOf("first"))
    }

    @Test
    fun `an entry that two records name is removed from its team once`() {
        val first = glow(FIRST_ID, "target", ChatFormatting.RED)
        val second = glow(SECOND_ID, "target", ChatFormatting.RED)

        unglow(second)
        unglow(first)

        assertNull(client.teamOf("target"))
    }

    @Test
    fun `an entry that two records name stays in the team while the newer one glows`() {
        val first = glow(FIRST_ID, "target", ChatFormatting.RED)
        val second = glow(SECOND_ID, "target", ChatFormatting.RED)

        unglow(first)

        assertEquals(teamIdOf(ChatFormatting.RED), client.teamOf("target"))

        unglow(second)

        assertNull(client.teamOf("target"))
    }

    @Test
    fun `an entry that moved to another color is not removed from its old team`() {
        val first = glow(FIRST_ID, "target", ChatFormatting.RED)
        glow(SECOND_ID, "target", ChatFormatting.BLUE)

        unglow(first)

        assertEquals(teamIdOf(ChatFormatting.BLUE), client.teamOf("target"))
    }

    @Test
    fun `an entry that a foreign team took is not removed when the glow is removed`() {
        val first = glow(FIRST_ID, "target", ChatFormatting.RED)
        client.send(foreignTeamPacket("target"))

        unglow(first)

        assertEquals(FOREIGN_TEAM, client.teamOf("target"))
    }

    @Test
    fun `a bundled foreign team keeps its entry when the glow is removed`() {
        val first = glow(FIRST_ID, "target", ChatFormatting.RED)
        client.send(ClientboundBundlePacket(listOf(foreignTeamPacket("target"))))

        unglow(first)

        assertEquals(FOREIGN_TEAM, client.teamOf("target"))
    }

    @Test
    fun `a foreign team packet that is still queued at the removal is respected`() {
        val first = glow(FIRST_ID, "target", ChatFormatting.RED)
        client.holdPackets()
        client.send(foreignTeamPacket("target"))
        unglow(first)

        client.releasePackets()

        assertEquals(FOREIGN_TEAM, client.teamOf("target"))
    }

    @Test
    fun `an entry that returns from a foreign team leaves the glow team again`() {
        val first = glow(FIRST_ID, "target", ChatFormatting.RED)
        client.send(foreignTeamPacket("target"))
        recolor(first, ChatFormatting.BLUE)

        unglow(first)

        assertNull(client.teamOf("target"))
    }

    /**
     * Connects a viewer and takes its glow data from a glow without a color, since the glowing API
     * of this version cannot convert a color on the test classpath.
     */
    private fun connect() {
        client = TeamClient(viewerUuid, packetHandlers)
        glowingApi.makeGlowing(
            UNCOLORED_ID,
            "uncolored",
            client.player,
            color = null,
            otherFlags = 0,
        )
        playerData = checkNotNull(glowingApi.getEntityPlayerData(client.player))
    }

    private fun glow(entityId: Int, entry: String, color: ChatFormatting): V26_1EntityGlowingData {
        val record = V26_1EntityGlowingData(
            playerData,
            entityId,
            entry,
            color,
            otherFlags = 0,
            glowingBridge,
            teamRegistry,
        )
        record.sendTeamColor().execute(client.player)

        return record
    }

    private fun recolor(record: V26_1EntityGlowingData, color: ChatFormatting) {
        record.color = color
        record.sendTeamColor().execute(client.player)
    }

    private fun unglow(record: V26_1EntityGlowingData) {
        record.removeFromTeam().execute(client.player)
    }

    private fun teamIdOf(color: ChatFormatting): String = teamRegistry.getByColor(color).teamId

    private fun foreignTeamPacket(entry: String): ClientboundSetPlayerTeamPacket {
        val serverScoreboard = Scoreboard()
        val team = serverScoreboard.addPlayerTeam(FOREIGN_TEAM)
        serverScoreboard.addPlayerToTeam(entry, team)

        return ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true)
    }

    /**
     * A viewer whose packets pass the registered handlers, and that applies the team packets it
     * receives as the client does. It fails on a removal of an entry that is not in the named team.
     */
    private class TeamClient(uuid: UUID, private val packetHandlers: PacketHandlerRegistry) {
        private val scoreboard = Scoreboard()
        private val serverPlayer = mockk<ServerPlayer>()
        private val heldPackets = ArrayList<Packet<*>>()
        private var isHolding = false
        val createdTeams = ArrayList<String>()
        val player = allocate<CraftPlayer>()

        init {
            val connection = mockk<ServerGamePacketListenerImpl>()
            every { connection.send(any()) } answers { send(firstArg()) }
            ServerPlayer::class.java.getField("connection").set(serverPlayer, connection)
            every { serverPlayer.uuid } returns uuid
            every { serverPlayer.bukkitEntity } returns player
            setField(player, "entity", serverPlayer)
        }

        fun teamOf(entry: String): String? = scoreboard.getPlayersTeam(entry)?.name

        fun send(packet: Packet<*>) {
            if (isHolding) {
                heldPackets.add(packet)
            } else {
                write(packet)
            }
        }

        fun holdPackets() {
            isHolding = true
        }

        fun releasePackets() {
            isHolding = false

            for (packet in heldPackets) {
                write(packet)
            }

            heldPackets.clear()
        }

        private fun write(packet: Packet<*>) {
            val passedOn = packetHandlers.dispatch(
                direction = PacketDirection.CLIENTBOUND,
                packet = packet,
                serverPlayer = serverPlayer,
                player = player,
            ) ?: return

            receive(passedOn as Packet<*>)
        }

        private fun receive(packet: Packet<*>) {
            when (packet) {
                is ClientboundBundlePacket -> for (subPacket in packet.subPackets()) {
                    receive(subPacket)
                }

                is ClientboundSetPlayerTeamPacket -> apply(packet)
            }
        }

        private fun apply(packet: ClientboundSetPlayerTeamPacket) {
            val team = if (packet.teamAction == ClientboundSetPlayerTeamPacket.Action.ADD) {
                createdTeams.add(packet.name)
                scoreboard.addPlayerTeam(packet.name)
            } else {
                scoreboard.getPlayerTeam(packet.name) ?: return
            }

            for (entry in packet.players) {
                if (packet.playerAction == ClientboundSetPlayerTeamPacket.Action.REMOVE) {
                    check(scoreboard.getPlayersTeam(entry) === team) {
                        "The client has no entry '$entry' in the team '${team.name}'."
                    }

                    scoreboard.removePlayerFromTeam(entry, team)
                } else {
                    scoreboard.addPlayerToTeam(entry, team)
                }
            }
        }
    }

    private companion object {
        const val FIRST_ID = 1
        const val SECOND_ID = 2
        const val UNCOLORED_ID = 3
        const val FOREIGN_TEAM = "nametag"
    }
}
