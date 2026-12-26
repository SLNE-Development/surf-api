package dev.slne.surf.api.paper.server.placeholder

/**
 * Records what the hook does with its holders, rejects the identifiers in [rejected] and fails to
 * detach those in [unloadable] as if the plugin's classes were gone.
 */
internal class RecordingProvider(
    override val pluginName: String = "recording",
    val events: ArrayList<String> = ArrayList(),
) : PlaceholderProviderHook {
    val rejected = HashSet<String>()
    val unloadable = HashSet<String>()

    override fun create(definition: ExpansionDefinition): ExpansionHolder {
        val identifier = definition.identifier

        return object : ExpansionHolder {
            override fun attach() {
                check(identifier !in rejected) { "Rejected $identifier" }

                events.add("attach $identifier")
            }

            override fun detach() {
                if (identifier in unloadable) throw NoClassDefFoundError(identifier)

                events.add("detach $identifier")
            }
        }
    }
}
