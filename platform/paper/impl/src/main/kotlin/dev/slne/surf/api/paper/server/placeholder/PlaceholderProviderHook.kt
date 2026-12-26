package dev.slne.surf.api.paper.server.placeholder

/**
 * Connects expansions to one placeholder plugin.
 *
 * Every supported plugin has one root bean, present only while that plugin is installed, so that
 * none of the plugin's types load without it.
 */
internal interface PlaceholderProviderHook {

    /**
     * The placeholder plugin's name.
     */
    val pluginName: String

    /**
     * Creates the holder of [definition].
     *
     * @param definition the expansion to connect
     * @return the holder, not attached yet
     */
    fun create(definition: ExpansionDefinition): ExpansionHolder
}

/**
 * Connects one [ExpansionDefinition] to one placeholder plugin.
 */
internal interface ExpansionHolder {

    /**
     * Registers the expansion with the placeholder plugin.
     *
     * @throws IllegalStateException if the plugin rejects the expansion
     */
    fun attach()

    /**
     * Unregisters the expansion from the placeholder plugin; called only after a successful
     * [attach].
     */
    fun detach()
}
