# surf-api-paper-scenario-owner

A Paper plugin that the bot-driven scenario tests name as the owner of temporary inventory
sessions that must outlive their owner. A test removes its jar to restart the server without the
plugin that began a session. The probe plugin of `local/paper-scenario-probe` stays enabled and
keeps observing.

The plugin also logs its enable hook and holds a `@PacketHandler` bean for
`PacketHandlerLifecycleScenarioTest`. While the file `fail-enable` exists in its data folder, its
enable hook registers a packet lore handler and fails.

Local only. See `local/paper-scenario-test`.
