package dev.slne.surf.api.command.internal

import dev.slne.surf.api.command.SuggestionContext
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience

/**
 * What an argument type suggests.
 *
 * @property isNativeKept whether the suggestions of the Brigadier type are offered as well
 * @property providers run in this order for every request
 */
@InternalSurfApi
class TypeSuggestions<in S : Audience>(
    val isNativeKept: Boolean,
    val providers: List<suspend SuggestionContext<S>.() -> Unit>,
)
