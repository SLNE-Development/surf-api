package dev.slne.surf.microservice.reliability.operation

import dev.slne.surf.microservice.api.InternalMicroserviceApi
import dev.slne.surf.nats.descriptor.NatsEvent

/**
 * An event a transactional handler published, held until its operation commits.
 *
 * @property aggregateId id of the entity the event is about, used in diagnostics only
 */
@InternalMicroserviceApi
public data class PendingEvent(public val event: NatsEvent, public val aggregateId: String?)
