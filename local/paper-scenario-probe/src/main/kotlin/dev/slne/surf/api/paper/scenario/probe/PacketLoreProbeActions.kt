package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.packet.SurfPaperPacketApi
import dev.slne.surf.api.paper.packet.lore.SurfPaperPacketLoreHandlerSimple
import dev.slne.surf.api.spring.SpringComponent
import net.kyori.adventure.text.Component
import org.bukkit.plugin.Plugin

/**
 * `lore-handler <pdc key> <line>`: registers a packet lore handler for items whose persistent data
 * container holds the key, which appends the line to the lore the client is shown.
 */
@SpringComponent
class LoreHandlerProbe(
    private val plugin: Plugin,
    private val packetApi: SurfPaperPacketApi,
) : ProbeAction {

    override val name = "lore-handler"

    override suspend fun run(arguments: List<String>): String {
        val (key, line) = arguments
        val handler = SurfPaperPacketLoreHandlerSimple { lore -> lore.add(Component.text(line)) }

        packetApi.registerPacketLoreListener(plugin, parseKey(key), handler)

        return "ok"
    }
}
