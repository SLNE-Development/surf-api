package dev.slne.surf.api.velocity.server.impl

import com.velocitypowered.api.proxy.ConnectionRequestBuilder
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.server.RegisteredServer
import dev.slne.surf.api.velocity.server.VelocityMain
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import java.util.*
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals

/**
 * FR-0070: `sendPlayerToServer` creates a connection request and never sends it.
 */
class FR0070ReproTest {

    private val playerUuid = UUID.fromString("00000000-0000-0000-0000-000000000070")
    private val sentRequests = mutableListOf<String>()

    private val request = mockk<ConnectionRequestBuilder>().also { request ->
        every { request.fireAndForget() } answers { sentRequests += "fireAndForget" }
        every { request.connect() } answers {
            sentRequests += "connect"
            CompletableFuture.completedFuture(mockk<ConnectionRequestBuilder.Result>())
        }
        every { request.connectWithIndication() } answers {
            sentRequests += "connectWithIndication"
            CompletableFuture.completedFuture(true)
        }
    }
    private val lobby = mockk<RegisteredServer>()
    private val player = mockk<Player>().also { player ->
        every { player.createConnectionRequest(lobby) } returns request
    }
    private val proxy = mockk<ProxyServer>().also { proxy ->
        every { proxy.getPlayer(playerUuid) } returns Optional.of(player)
        every { proxy.getServer("lobby") } returns Optional.of(lobby)
    }

    @Test
    fun `sendPlayerToServer sends the connection request it creates`() {
        val main = mockk<VelocityMain>()
        every { main.server } returns proxy
        VelocityMain.instance = main

        SurfApiVelocityImpl().sendPlayerToServer(playerUuid, "lobby")

        assertEquals(
            1,
            sentRequests.size,
            "the connection request for the player was created but never sent",
        )
    }
}
