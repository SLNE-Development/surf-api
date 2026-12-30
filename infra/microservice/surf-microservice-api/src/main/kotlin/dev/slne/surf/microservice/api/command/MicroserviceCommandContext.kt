package dev.slne.surf.microservice.api.command

import dev.slne.surf.api.command.SurfCommandContext

/**
 * One execution of a [MicroserviceCommand].
 */
public typealias MicroserviceCommandContext = SurfCommandContext<MicroserviceCommandSender>
