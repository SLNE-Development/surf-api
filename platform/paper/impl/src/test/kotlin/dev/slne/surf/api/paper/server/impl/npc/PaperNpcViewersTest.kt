package dev.slne.surf.api.paper.server.impl.npc

import dev.slne.surf.api.npc.impl.NpcBody
import dev.slne.surf.api.npc.impl.NpcState
import dev.slne.surf.api.npc.impl.NpcStateChange
import dev.slne.surf.api.npc.impl.body.NpcBodies
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerJoinEvent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PaperNpcViewersTest {

    private val fake = FakeNpcServer()
    private val viewer = fake.join()
    private val stranger = fake.join()
    private val npc = fake.viewerNpc(setOf(viewer.uniqueId))

    private val tagged = NpcState(
        location = fake.location,
        nameTag = Component.text("Guide"),
        viewers = setOf(viewer.uniqueId),
    )
    private val untagged = tagged.copy(nameTag = null)

    @AfterEach
    fun closeServer() {
        fake.close()
    }

    @Test
    fun `both entities of a viewer npc are hidden by default before they enter the world`() {
        spawn(tagged)

        verifyOrder {
            fake.mannequin.isVisibleByDefault = false
            fake.world.addEntity(fake.mannequin)
        }
        verifyOrder {
            fake.nameTag.isVisibleByDefault = false
            fake.world.addEntity(fake.mannequin)
        }
    }

    @Test
    fun `the entities of a global npc stay visible by default`() {
        assertNotNull(fake.platform.spawn(fake.npc(), tagged.copy(viewers = emptySet())))

        verify(exactly = 0) {
            fake.mannequin.isVisibleByDefault = any()
            fake.nameTag.isVisibleByDefault = any()
        }
        assertShownNothing(viewer)
    }

    @Test
    fun `a spawn shows both entities to the viewers and to no other player`() {
        spawn(tagged)

        verifyOrder {
            fake.world.addEntity(fake.mannequin)
            viewer.showEntity(fake.plugin, fake.mannequin)
            viewer.showEntity(fake.plugin, fake.nameTag)
        }
        assertShownNothing(stranger)
    }

    @Test
    fun `a refused spawn shows nothing`() {
        fake.isRefused = { it === fake.nameTag }

        assertNull(fake.platform.spawn(npc, tagged))

        assertShownNothing(viewer)
    }

    @Test
    fun `a new viewer is shown the body and a removed one no longer sees it`() {
        val body = spawn(tagged)
        val changed = tagged.copy(viewers = setOf(stranger.uniqueId))

        body.apply(NpcStateChange(previous = tagged, state = changed))

        verify {
            viewer.hideEntity(fake.plugin, fake.mannequin)
            viewer.hideEntity(fake.plugin, fake.nameTag)
            stranger.showEntity(fake.plugin, fake.mannequin)
            stranger.showEntity(fake.plugin, fake.nameTag)
        }
        verify(exactly = 0) { stranger.hideEntity(any(), any()) }
    }

    @Test
    fun `a viewer is shown the body once and again after a rejoin`() {
        val body = spawn(tagged)
        body.apply(NpcStateChange(previous = tagged, state = tagged))
        verify(exactly = 1) { viewer.showEntity(fake.plugin, fake.mannequin) }

        fake.quit(viewer)
        val rejoined = fake.join(viewer.uniqueId)
        body.apply(NpcStateChange(previous = tagged, state = tagged))

        verify(exactly = 1) {
            rejoined.showEntity(fake.plugin, fake.mannequin)
            rejoined.showEntity(fake.plugin, fake.nameTag)
        }
    }

    @Test
    fun `a viewer who is offline at the spawn is shown the body after joining`() {
        fake.quit(viewer)
        val body = spawn(tagged)

        val joined = fake.join(viewer.uniqueId)
        body.apply(NpcStateChange(previous = tagged, state = tagged))

        assertShownNothing(viewer)
        verify { joined.showEntity(fake.plugin, fake.mannequin) }
    }

    @Test
    fun `a name tag that is added later is hidden by default and shown to the viewers`() {
        val body = spawn(untagged)

        body.apply(NpcStateChange(previous = untagged, state = tagged))

        verifyOrder {
            fake.nameTag.isVisibleByDefault = false
            fake.world.addEntity(fake.nameTag)
            viewer.showEntity(fake.plugin, fake.nameTag)
        }
        verify(exactly = 1) { viewer.showEntity(fake.plugin, fake.mannequin) }
        assertShownNothing(stranger)
    }

    @Test
    fun `a viewer who is removed as the name tag is added is not shown it`() {
        val body = spawn(untagged)

        body.apply(NpcStateChange(previous = untagged, state = tagged.copy(viewers = emptySet())))

        verify(exactly = 0) { viewer.showEntity(fake.plugin, fake.nameTag) }
    }

    @Test
    fun `a join asks for the npcs of the player to be shown`() {
        val bodies = mockk<NpcBodies>(relaxed = true)
        val join = mockk<PlayerJoinEvent>()
        every { join.player } returns viewer

        PaperNpcViewerListener(bodies).onJoin(join)

        val viewerUuid = viewer.uniqueId
        verify { bodies.viewerJoined(viewerUuid) }
    }

    private fun spawn(state: NpcState): NpcBody {
        return assertNotNull(fake.platform.spawn(npc, state))
    }

    private fun assertShownNothing(player: Player) {
        verify(exactly = 0) { player.showEntity(any(), any()) }
    }
}
