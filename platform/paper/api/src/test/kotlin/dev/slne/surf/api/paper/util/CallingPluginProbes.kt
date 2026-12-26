package dev.slne.surf.api.paper.util

import dev.slne.surf.api.paper.placeholder.ManualPlaceholderExpansion
import org.bukkit.NamespacedKey
import org.bukkit.plugin.java.JavaPlugin

/**
 * Calls the caller-sensitive helpers of `bukkit-util.kt`. The tests assert that the helpers resolve
 * this class, so it must not be the test class.
 */
class CallingPluginProbe {

    fun viaDefaultDepth(): JavaPlugin = getCallingPlugin()

    fun viaDepthZero(): JavaPlugin = getCallingPlugin(0)

    fun viaDepthOne(): JavaPlugin = getCallingPlugin(1)

    fun viaNamespacedKey(): NamespacedKey = namespacedKey("probe")

    fun viaExpansion(): ManualPlaceholderExpansion {
        return ManualPlaceholderExpansion("probe", emptyList())
    }

    fun viaExpansionSubclass(): ManualPlaceholderExpansion = ProbeExpansion()

    private class ProbeExpansion : ManualPlaceholderExpansion("probe", emptyList())
}

/**
 * Calls [CallingPluginProbe], so the probe has a caller that is neither the test class nor the probe.
 */
class CallingPluginCaller(private val probe: CallingPluginProbe = CallingPluginProbe()) {

    fun depthOne(): JavaPlugin = probe.viaDepthOne()
}
