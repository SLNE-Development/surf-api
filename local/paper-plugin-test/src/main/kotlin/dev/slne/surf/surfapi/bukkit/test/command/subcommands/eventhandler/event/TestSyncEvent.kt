package dev.slne.surf.surfapi.bukkit.test.command.subcommands.eventhandler.event

import dev.slne.surf.api.event.SurfSyncEvent
import java.util.*

/**
 * The synchronous event of the test plugin, fired to exercise the surf event bus.
 */
data class TestSyncEvent(
    val playerUuid: UUID,
    val message: String,
) : SurfSyncEvent()
