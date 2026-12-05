package dev.slne.surf.api.paper.time

/**
 * The result of a smooth time skip.
 */
enum class TimeSkipResult {
    /**
     * The skip ran to its last step.
     *
     * The world does not necessarily hold the target time: a `ClockTimeSkipEvent` listener can
     * cancel or change any step, and other code can set the time during the skip.
     */
    SUCCESS,

    /**
     * Another skip of the world was running, so the time was not changed.
     */
    ALREADY_SKIPPING,
    ;

    val isSuccess: Boolean
        get() = this == SUCCESS
}
