package dev.slne.surf.api.command.impl.registration

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import kotlinx.coroutines.CoroutineScope

/**
 * Who a set of commands belongs to: a plugin, or surf-api itself.
 *
 * @property name the name of the owner in messages
 * @property scope the scope that the commands run in
 */
@InternalSurfApi
class CommandOwner(val name: String, val scope: CoroutineScope)
