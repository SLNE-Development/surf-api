package dev.slne.surf.api.paper.scenario.owner

/**
 * The log lines through which the packet handler scenario reads the owner plugin.
 *
 * Every line is `SURF-SCENARIO-OWNER <kind>`, followed by a detail on the handler lines.
 */
object OwnerProtocol {

    /**
     * The prefix of every line the owner plugin logs.
     */
    const val MARKER = "SURF-SCENARIO-OWNER"

    /**
     * Logged when the plugin's enable hook starts.
     */
    const val ENABLED = "enabled"

    /**
     * Logged when the plugin's enable hook fails on purpose, with [FAIL_ENABLE_FILE] present.
     */
    const val ENABLE_FAILED = "enable-failed"

    /**
     * Logged with the suggestion command as detail when the packet handler starts.
     */
    const val HANDLER_START = "handler-start"

    /**
     * Logged with the suggestion command as detail when the packet handler returns.
     */
    const val HANDLER_END = "handler-end"

    /**
     * The file in the plugin's data folder that makes the enable hook fail.
     */
    const val FAIL_ENABLE_FILE = "fail-enable"

    /**
     * The persistent data key of the items that the lore handler of a failing enable applies to.
     */
    const val LORE_KEY = "surfscenarioowner:lore"
}
