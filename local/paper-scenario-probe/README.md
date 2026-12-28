# surf-api-paper-scenario-probe

The Paper plugin that the bot-driven scenario tests install. It answers console requests about
inventories, blocks, block data and dropped items, uses surf-api features such as packet lore and
visualizers on request, and logs what players do.

- `ProbeProtocol`: the console command and the log lines the tests read
- `ProbeAction`: one request; a new bean that implements it adds a request
- `ProbeEventLog`: logs joins, quits, deaths, respawns and opened and closed inventories
- `DslProbeCommand`: `/dslprobe`, a command of surf-api's command DSL

Local only. See `local/paper-scenario-test`.
