package dev.slne.surf.api.npc.contract

/**
 * The behaviour of NPCs that every platform shows, as named cases without a test framework.
 *
 * A platform runs each case with [run] on its own [NpcContractHarness] and reports the results with
 * its own test framework or log. It may skip a case only with a reason.
 */
object NpcContract {

    val cases: List<NpcContractCase> = settingCases +
        viewerCases +
        clickCases +
        rotationCases +
        lifecycleCases

    /**
     * Runs [case] on a new harness, unless [skips] names it.
     *
     * @param skips the cases that the platform cannot run, as a reason by case name
     * @param newHarness creates the harness of the case, which is closed afterwards
     * @throws IllegalArgumentException if a skip names no case or gives no reason
     */
    fun run(
        case: NpcContractCase,
        skips: Map<String, String> = emptyMap(),
        newHarness: () -> NpcContractHarness,
    ): NpcContractResult {
        requireReasons(skips)

        val reason = skips[case.name]
        if (reason != null) return NpcContractResult.Skipped(reason)

        return try {
            newHarness().use(case.steps)
            NpcContractResult.Passed
        } catch (e: Throwable) {
            NpcContractResult.Failed(e)
        }
    }

    private fun requireReasons(skips: Map<String, String>) {
        val names = cases.mapTo(HashSet()) { it.name }

        for ((name, reason) in skips) {
            require(name in names) { "The NPC contract has no case '$name' to skip." }
            require(reason.isNotBlank()) { "The skip of the case '$name' has no reason." }
        }
    }
}

/**
 * One case of the [NpcContract].
 *
 * @property name what the case shows, unique within the contract
 * @property steps drives a harness and throws if the platform behaves differently
 */
class NpcContractCase(val name: String, internal val steps: NpcContractHarness.() -> Unit)

/**
 * How one case of the [NpcContract] ended.
 */
sealed interface NpcContractResult {

    data object Passed : NpcContractResult

    data class Skipped(val reason: String) : NpcContractResult

    data class Failed(val failure: Throwable) : NpcContractResult
}
