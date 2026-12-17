package dev.slne.surf.api.paper.scenario.owner

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.spring.SurfLifecycle
import org.bukkit.plugin.Plugin
import org.springframework.stereotype.Component
import kotlin.io.path.div
import kotlin.io.path.exists

/**
 * Logs the owner plugin's enable and disable hooks, and fails the enable hook while the file
 * [OwnerProtocol.FAIL_ENABLE_FILE] exists in the plugin's data folder.
 */
@Component
class OwnerLifecycle(private val plugin: Plugin) : SurfLifecycle {

    private val log = logger()

    override suspend fun onEnable() {
        log.atInfo()
            .log("%s %s", OwnerProtocol.MARKER, OwnerProtocol.ENABLED)

        if ((plugin.dataPath / OwnerProtocol.FAIL_ENABLE_FILE).exists()) {
            log.atInfo()
                .log("%s %s", OwnerProtocol.MARKER, OwnerProtocol.ENABLE_FAILED)

            error("The owner plugin was told to fail its enable hook")
        }
    }

    override suspend fun onDisable() {
        log.atInfo()
            .log("%s %s", OwnerProtocol.MARKER, OwnerProtocol.DISABLE_HOOK)
    }
}
