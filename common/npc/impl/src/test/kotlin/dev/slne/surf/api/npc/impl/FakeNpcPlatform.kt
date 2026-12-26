package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcLocation
import net.kyori.adventure.key.Key
import kotlin.concurrent.thread

data class FakeItem(var type: String)

class FakeNpcPlatform : NpcPlatform {

    var isAvailable = true

    override fun requireAvailable() {
        check(isAvailable) { "This server has no NPC support." }
    }

    override fun copyItem(item: Any): Any {
        return (item as FakeItem).copy()
    }

    override fun isChunkLoaded(location: NpcLocation): Boolean = false

    override fun execute(location: NpcLocation, task: () -> Unit): Boolean = false

    override fun spawn(npc: ManagedNpc, state: NpcState): NpcBody? = null
}

val SPAWN = NpcLocation(worldKey = Key.key("overworld"), x = 0.5, y = 64.0, z = 0.5)

fun onAnotherThread(action: () -> Unit) {
    thread(block = action).join()
}
