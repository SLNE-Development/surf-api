package dev.slne.surf.api.paper.scenario.owner

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.paper.packet.SurfPaperPacketApi
import dev.slne.surf.api.paper.packet.lore.SurfPaperPacketLoreHandlerSimple
import dev.slne.surf.api.spring.SpringComponent
import dev.slne.surf.api.spring.SurfLifecycle
import net.kyori.adventure.text.Component
import org.bukkit.NamespacedKey
import org.bukkit.plugin.Plugin
import kotlin.io.path.div
import kotlin.io.path.exists

/**
 * Logs the owner plugin's enable hook, and fails it while the file
 * [OwnerProtocol.FAIL_ENABLE_FILE] exists in the plugin's data folder.
 *
 * Before it fails, the hook registers a packet lore handler for [OwnerProtocol.LORE_KEY]. No
 * handler is registered otherwise, because a lore handler also rewrites the state ids of container
 * clicks, which other scenarios rely on.
 */
@SpringComponent
class OwnerLifecycle(
    private val plugin: Plugin,
    private val packetApi: SurfPaperPacketApi,
) : SurfLifecycle {

    private val log = logger()

    override suspend fun onEnable() {
        log.atInfo()
            .log("%s %s", OwnerProtocol.MARKER, OwnerProtocol.ENABLED)

        if ((plugin.dataPath / OwnerProtocol.FAIL_ENABLE_FILE).exists()) {
            registerLoreHandler()
            log.atInfo()
                .log("%s %s", OwnerProtocol.MARKER, OwnerProtocol.ENABLE_FAILED)

            error("The owner plugin was told to fail its enable hook")
        }
    }

    private fun registerLoreHandler() {
        val handler = SurfPaperPacketLoreHandlerSimple { lore ->
            lore.add(Component.text("OwnerLore"))
        }
        val key = checkNotNull(NamespacedKey.fromString(OwnerProtocol.LORE_KEY))

        packetApi.registerPacketLoreListener(plugin, key, handler)
    }
}
