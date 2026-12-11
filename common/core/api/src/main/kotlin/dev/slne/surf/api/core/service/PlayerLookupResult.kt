package dev.slne.surf.api.core.service

/**
 * The outcome of a [PlayerLookupService] lookup.
 *
 * [NotFound] is a definitive answer: the player does not exist. [Unavailable] means no API
 * answered, for example after a failure or a rate limit; it says nothing about the player and is
 * never cached.
 */
sealed interface PlayerLookupResult<out T> {

    /**
     * The player exists; [value] is the UUID or name the lookup returned.
     */
    data class Found<out T>(val value: T) : PlayerLookupResult<T>

    /**
     * The player does not exist.
     */
    data object NotFound : PlayerLookupResult<Nothing>

    /**
     * No API answered; the lookup can succeed on a later attempt.
     */
    data object Unavailable : PlayerLookupResult<Nothing>
}
