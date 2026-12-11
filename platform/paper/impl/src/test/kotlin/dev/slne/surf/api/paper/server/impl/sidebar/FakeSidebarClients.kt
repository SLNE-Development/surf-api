package dev.slne.surf.api.paper.server.impl.sidebar

import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.paper.nms.common.scoreboard.PlayerNmsScoreboard
import dev.slne.surf.api.paper.nms.common.scoreboard.PlayerNmsScoreboardFactory
import dev.slne.surf.api.paper.sidebar.SidebarLine
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * The sidebar state of one client: the objectives it knows and the one its sidebar slot shows.
 *
 * Mirrors the vanilla rules the sidebar relies on: removing the displayed objective empties the
 * slot, and a display packet shows an objective the client already knows.
 */
internal class FakeSidebarClient {
    private val titles = HashMap<String, Component>()
    private var displayedId: String? = null

    @Synchronized
    fun add(id: String, title: Component) {
        titles[id] = title
    }

    @Synchronized
    fun display(id: String) {
        displayedId = id
    }

    @Synchronized
    fun remove(id: String) {
        titles.remove(id)

        if (displayedId == id) {
            displayedId = null
        }
    }

    @Synchronized
    fun displayedTitle(): Component? {
        return displayedId?.let(titles::get)
    }

    @Synchronized
    fun knows(title: Component): Boolean {
        return title in titles.values
    }
}

/**
 * Writes its packets into a [FakeSidebarClient] instead of a connection.
 */
internal class FakeSidebarOperation(
    private val actions: MutableList<() -> Unit> = ArrayList(),
) : PacketOperation {

    override fun execute(player: Player) {
        for (action in actions) {
            action()
        }
    }

    override fun add(operation: PacketOperation): PacketOperation {
        actions.addAll((operation as FakeSidebarOperation).actions)

        return this
    }

    override fun isEmpty(): Boolean {
        return actions.isEmpty()
    }

    override fun plus(other: PacketOperation): PacketOperation {
        return FakeSidebarOperation(ArrayList(actions)).add(other)
    }
}

internal class FakeSidebarScoreboard(
    player: Player,
    private val client: FakeSidebarClient,
) : PlayerNmsScoreboard(player) {

    override fun createObjective(title: Component): PacketOperation {
        return operation { client.add(id, title) }
    }

    override fun displayObjective(): PacketOperation {
        return operation { client.display(id) }
    }

    override fun updateObjective(title: Component): PacketOperation {
        return operation { client.add(id, title) }
    }

    override fun removeObjective(): PacketOperation {
        return operation { client.remove(id) }
    }

    override fun setScore(owner: String, score: Int, line: SidebarLine): PacketOperation {
        return FakeSidebarOperation()
    }

    override fun resetScore(owner: String): PacketOperation {
        return FakeSidebarOperation()
    }

    private fun operation(action: () -> Unit): PacketOperation {
        return FakeSidebarOperation(arrayListOf(action))
    }
}

internal class FakeSidebarScoreboards : PlayerNmsScoreboardFactory {
    private val clients = ConcurrentHashMap<UUID, FakeSidebarClient>()

    fun clientOf(player: Player): FakeSidebarClient {
        return clients.computeIfAbsent(player.uniqueId) { FakeSidebarClient() }
    }

    override fun create(player: Player): PlayerNmsScoreboard {
        return FakeSidebarScoreboard(player, clientOf(player))
    }
}
