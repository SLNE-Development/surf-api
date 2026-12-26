package dev.slne.surf.api.paper.server.nms.v26_3.glow.entity

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import java.util.*
import java.util.concurrent.ConcurrentHashMap

@NmsUseWithCaution
data class EntityPlayerData(val uuid: UUID) {
    val entities = ConcurrentHashMap<Int, V26_3EntityGlowingData>()

    /**
     * The record that last added each team entry to a glow team, the only one that takes the entry
     * out again.
     *
     * Two records can share an entry: a player who rejoins keeps the name and gets a new entity id.
     */
    val recordsByEntry = ConcurrentHashMap<String, V26_3EntityGlowingData>()

    /**
     * The name of the glow team that holds each entry on the viewer's client, as the team packets
     * passed on to the client leave it.
     *
     * The client disconnects on a removal of an entry that is not in the named team.
     */
    val clientTeamsByEntry = ConcurrentHashMap<String, String>()
}
