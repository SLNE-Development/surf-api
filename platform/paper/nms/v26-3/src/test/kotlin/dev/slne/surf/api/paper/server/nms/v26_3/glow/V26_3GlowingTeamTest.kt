package dev.slne.surf.api.paper.server.nms.v26_3.glow

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.common.PacketHandlerDiscovery
import dev.slne.surf.api.paper.nms.common.PacketHandlerRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.V26_3SurfPaperNmsGlowingBridgeImpl
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.allocate
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.packets.V26_3PacketOperationImpl
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.setField
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.V26_3PacketRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.rawPacketDirectionOf
import dev.slne.surf.api.paper.server.nms.v26_3.packet.listener.V26_3GlowingPacketListener
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.papermc.paper.adventure.PaperAdventure
import net.kyori.adventure.text.format.NamedTextColor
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
 * The team packets of the glowing API keep the teams of a viewer's client consistent with the glows
 * that the viewer was given, also when other teams take the glowing entries.
 */
@OptIn(NmsUseWithCaution::class)
@Suppress("ClassName")
class V26_3GlowingTeamTest {

    private val teamRegistry = V26_3TeamRegistry()
    private val glowingBridge = V26_3SurfPaperNmsGlowingBridgeImpl()
    private val glowingApi = V26_3SurfGlowingApiImpl(glowingBridge, teamRegistry, mockk<Plugin>())
    private val packetHandlers = PacketHandlerRegistry(V26_3PacketRegistry())
    private val viewerUuid = UUID.randomUUID()
    private lateinit var client: TeamClient

    @BeforeTest
    fun connectViewer() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
        mockkObject(PacketOperation.Companion)
        every { PacketOperation.start() } answers { V26_3PacketOperationImpl.empty() }
        PacketHandlerDiscovery(packetHandlers, ::rawPacketDirectionOf).register(
            Any(),
            V26_3GlowingPacketListener(glowingApi, glowingBridge, teamRegistry),
        )
        client = TeamClient(viewerUuid, packetHandlers)
    }

    @AfterTest
    fun restorePacketOperations() {
        unmockkObject(PacketOperation.Companion)
    }

    @Test
    fun `every entity of a color leaves the team when its glow is removed`() {
        glow(FIRST_ID, "first", NamedTextColor.RED)
        glow(SECOND_ID, "second", NamedTextColor.RED)

        unglow(FIRST_ID)
        unglow(SECOND_ID)

        assertNull(client.teamOf("first"))
        assertNull(client.teamOf("second"))
    }

    @Test
    fun `every entity of a color leaves the team when its glow loses the color`() {
        glow(FIRST_ID, "first", NamedTextColor.RED)
        glow(SECOND_ID, "second", NamedTextColor.RED)

        glow(FIRST_ID, "first", color = null)
        glow(SECOND_ID, "second", color = null)

        assertNull(client.teamOf("first"))
        assertNull(client.teamOf("second"))
    }

    @Test
    fun `an entity that changes its color leaves only the new team`() {
        glow(FIRST_ID, "first", NamedTextColor.RED)
        glow(SECOND_ID, "second", NamedTextColor.RED)
        glow(FIRST_ID, "first", NamedTextColor.BLUE)

        assertEquals(teamIdOf(NamedTextColor.BLUE), client.teamOf("first"))

        unglow(FIRST_ID)
        unglow(SECOND_ID)

        assertNull(client.teamOf("first"))
        assertNull(client.teamOf("second"))
    }

    @Test
    fun `a viewer is sent the team of a color once`() {
        glow(FIRST_ID, "first", NamedTextColor.RED)
        unglow(FIRST_ID)

        glow(SECOND_ID, "second", NamedTextColor.RED)

        assertEquals(listOf(teamIdOf(NamedTextColor.RED)), client.createdTeams)
        assertEquals(teamIdOf(NamedTextColor.RED), client.teamOf("second"))
    }

    @Test
    fun `a viewer who rejoins is sent the team again`() {
        glow(FIRST_ID, "first", NamedTextColor.RED)
        glowingApi.removeAllGlowingOnQuit(client.player)
        val rejoinedClient = TeamClient(viewerUuid, packetHandlers)

        glow(FIRST_ID, "first", NamedTextColor.RED, rejoinedClient)

        assertEquals(teamIdOf(NamedTextColor.RED), rejoinedClient.teamOf("first"))
    }

    @Test
    fun `an entry that two records name is removed from its team once`() {
        glow(FIRST_ID, "target", NamedTextColor.RED)
        glow(SECOND_ID, "target", NamedTextColor.RED)

        unglow(SECOND_ID)
        unglow(FIRST_ID)

        assertNull(client.teamOf("target"))
    }

    @Test
    fun `an entry that two records name stays in the team while the newer one glows`() {
        glow(FIRST_ID, "target", NamedTextColor.RED)
        glow(SECOND_ID, "target", NamedTextColor.RED)

        unglow(FIRST_ID)

        assertEquals(teamIdOf(NamedTextColor.RED), client.teamOf("target"))

        unglow(SECOND_ID)

        assertNull(client.teamOf("target"))
    }

    @Test
    fun `an entry that moved to another color is not removed from its old team`() {
        glow(FIRST_ID, "target", NamedTextColor.RED)
        glow(SECOND_ID, "target", NamedTextColor.BLUE)

        unglow(FIRST_ID)

        assertEquals(teamIdOf(NamedTextColor.BLUE), client.teamOf("target"))
    }

    @Test
    fun `an entry that a foreign team took is not removed when the glow is removed`() {
        glow(FIRST_ID, "target", NamedTextColor.RED)
        client.send(foreignTeamPacket("target"))

        unglow(FIRST_ID)

        assertEquals(FOREIGN_TEAM, client.teamOf("target"))
    }

    @Test
    fun `a bundled foreign team keeps its entry when the glow loses the color`() {
        glow(FIRST_ID, "target", NamedTextColor.RED)
        client.send(ClientboundBundlePacket(listOf(foreignTeamPacket("target"))))

        glow(FIRST_ID, "target", color = null)

        assertEquals(FOREIGN_TEAM, client.teamOf("target"))
    }

    @Test
    fun `a foreign team packet that is still queued at the removal is respected`() {
        glow(FIRST_ID, "target", NamedTextColor.RED)
        client.holdPackets()
        client.send(foreignTeamPacket("target"))
        unglow(FIRST_ID)

        client.releasePackets()

        assertEquals(FOREIGN_TEAM, client.teamOf("target"))
    }

    @Test
    fun `an entry that returns from a foreign team leaves the glow team again`() {
        glow(FIRST_ID, "target", NamedTextColor.RED)
        client.send(foreignTeamPacket("target"))
        glow(FIRST_ID, "target", NamedTextColor.BLUE)

        unglow(FIRST_ID)

        assertNull(client.teamOf("target"))
    }

    private fun glow(
        entityId: Int,
        entry: String,
        color: NamedTextColor?,
        viewer: TeamClient = client,
    ) {
        glowingApi.makeGlowing(entityId, entry, viewer.player, color, otherFlags = 0)
    }

    private fun unglow(entityId: Int) {
        glowingApi.removeGlowing(entityId, client.player)
    }

    private fun teamIdOf(color: NamedTextColor): String {
        val vanillaColor = checkNotNull(PaperAdventure.asVanilla(color))

        return teamRegistry.getByColor(vanillaColor).teamId
    }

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
        const val FOREIGN_TEAM = "nametag"
    }
}
