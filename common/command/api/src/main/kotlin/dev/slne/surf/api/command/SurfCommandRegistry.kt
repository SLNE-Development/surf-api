package dev.slne.surf.api.command

import dev.slne.surf.api.spring.SurfApiBean
import net.kyori.adventure.audience.Audience
import org.jetbrains.annotations.ApiStatus

/**
 * Registers the commands of one owner, such as a plugin.
 *
 * A command bean needs no registry: surf-api registers the [SurfCommand] beans of a plugin before
 * its `onEnable` hooks run. Inject the registry, which is bound to the plugin, for commands that a
 * hook builds from data.
 *
 * It takes commands until the enable phase of its owner ends. They can be used once the enable has
 * succeeded, and none can be removed. A command that is available only at times has a requirement,
 * see [CommandScope.requires].
 *
 * Any thread may use it.
 *
 * @param S the sender type of the platform
 */
@SurfApiBean
@ApiStatus.NonExtendable
interface SurfCommandRegistry<out S : Audience> {

    /**
     * Registers [command] under its name and aliases.
     *
     * @throws CommandDefinitionException if the definition of [command] is wrong, or if one of its
     *   labels is taken
     * @throws IllegalStateException after the enable phase of the owner
     */
    @Throws(CommandDefinitionException::class)
    fun register(command: SurfCommand<in S>)
}
