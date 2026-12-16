package dev.slne.surf.api.minestom.server.player

import dev.slne.surf.api.minestom.chat.SignedChat
import dev.slne.surf.api.minestom.chat.chatSessionHolder
import dev.slne.surf.api.minestom.server.surfMinestomServer
import dev.slne.surf.api.minestom.visibility.PlayerVisibility
import dev.slne.surf.api.spring.SurfContexts
import net.minestom.server.coordinate.Pos
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.getBean

@EnvTest
class FeatureServicesTest {

    @Test
    fun `a server without the feature modules still has the player visibility bean`(env: Env) {
        val api = surfMinestomServer()

        try {
            val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)
            val visibility = SurfContexts.root.getBean<PlayerVisibility>()

            assertSame(visibility, PlayerVisibility.instance)
            assertFalse(visibility.isManaged(player))
            assertFalse(visibility.isLimited(player))
        } finally {
            api.shutdown()
        }
    }

    @Test
    fun `a server without the feature modules still has the signed chat bean`(env: Env) {
        val api = surfMinestomServer()

        try {
            val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)
            val signedChat = SurfContexts.root.getBean<SignedChat>()

            assertSame(signedChat, SignedChat.instance)
            assertNull(signedChat.holder(player))
            assertNull(signedChat.holder(player.uuid))
            assertNull(player.chatSessionHolder)
        } finally {
            api.shutdown()
        }
    }
}
