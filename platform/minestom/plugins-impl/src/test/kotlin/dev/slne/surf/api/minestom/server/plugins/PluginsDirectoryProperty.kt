package dev.slne.surf.api.minestom.server.plugins

import dev.slne.surf.api.minestom.server.impl.PluginsDirectory
import java.nio.file.Path

/**
 * Runs [block] with the plugins directory set to [directory], then restores the previous value of
 * the system property.
 */
internal fun <T> withPluginsDirectory(directory: Path, block: () -> T): T {
    val previous = System.getProperty(PluginsDirectory.PROPERTY)
    System.setProperty(PluginsDirectory.PROPERTY, directory.toString())

    try {
        return block()
    } finally {
        if (previous == null) {
            System.clearProperty(PluginsDirectory.PROPERTY)
        } else {
            System.setProperty(PluginsDirectory.PROPERTY, previous)
        }
    }
}
