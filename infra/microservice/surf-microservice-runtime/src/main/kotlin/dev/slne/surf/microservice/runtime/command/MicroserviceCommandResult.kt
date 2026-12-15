package dev.slne.surf.microservice.runtime.command

/**
 * Outcome of a command invocation, as reported to the caller.
 */
internal sealed interface MicroserviceCommandResult {
    /**
     * The command completed. `microservicectl` exits with code `0`.
     */
    data object Success : MicroserviceCommandResult

    /**
     * The command failed. `microservicectl` exits with code `1`.
     *
     * @property message the failure message, safe to show to the caller
     */
    data class Failure(val message: String) : MicroserviceCommandResult
}
