package dev.slne.surf.api.command.contract

/**
 * The behaviour of commands that every platform shows, as named cases without a test framework.
 *
 * A platform runs each case with [run] on its own [CommandContractHarness] and reports the results
 * with its own test framework or log. No two cases use the same command label, so a platform may
 * register the commands of all cases with one dispatcher.
 */
object CommandContract {

    val cases: List<CommandContractCase> = permissionCases +
            requirementCases +
            executionCases +
            argumentCases +
            suggestionCases +
            structureCases

    /**
     * Runs [case] on a new harness, unless the harness lacks a feature that the case needs.
     *
     * @param newHarness creates the harness of the case, which is closed afterwards
     */
    fun run(
        case: CommandContractCase,
        newHarness: () -> CommandContractHarness,
    ): CommandContractResult {
        return try {
            newHarness().use { harness -> runOn(harness, case) }
        } catch (e: Throwable) {
            CommandContractResult.Failed(e)
        }
    }

    private fun runOn(
        harness: CommandContractHarness,
        case: CommandContractCase,
    ): CommandContractResult {
        val missing = case.features.firstOrNull { it in harness.missingFeatures }
        if (missing != null) {
            val reason = harness.missingFeatures.getValue(missing)
            require(reason.isNotBlank()) { "The harness lacks $missing without a reason." }

            return CommandContractResult.NotOffered(reason)
        }

        case.steps(harness)

        return CommandContractResult.Passed
    }
}

/**
 * One case of the [CommandContract].
 *
 * @property name what the case shows, unique within the contract
 * @property features what a harness has to offer to run the case
 * @property steps drives a harness and throws if the platform behaves differently
 */
class CommandContractCase(
    val name: String,
    val features: Set<CommandContractFeature> = emptySet(),
    internal val steps: CommandContractHarness.() -> Unit,
)

/**
 * A part of the behaviour that not every platform has.
 */
enum class CommandContractFeature {
    /**
     * A sender can ask for the suggestions of a line.
     */
    SUGGESTIONS,

    /**
     * Senders hold some permissions and not others.
     */
    PERMISSIONS,

    /**
     * The number that `executesResult` returns reaches whoever ran the line.
     */
    RESULTS,

    /**
     * A thread owns each sender, and an executor starts and resumes on it.
     */
    OWNING_THREADS,

    /**
     * A client is shown the commands that its sender may use.
     */
    CLIENT_TREE,

    /**
     * A sender can leave while a request of it is pending.
     */
    DISCONNECT,

    /**
     * The platform has a help that shows the commands.
     */
    HELP,

    /**
     * The server knows players, so that `offlinePlayer()` can be resolved.
     */
    OFFLINE_PLAYERS,
}

/**
 * How one case of the [CommandContract] ended.
 */
sealed interface CommandContractResult {

    data object Passed : CommandContractResult

    /**
     * The case did not run, because the platform lacks a feature that it needs.
     */
    data class NotOffered(val reason: String) : CommandContractResult

    data class Failed(val failure: Throwable) : CommandContractResult
}
