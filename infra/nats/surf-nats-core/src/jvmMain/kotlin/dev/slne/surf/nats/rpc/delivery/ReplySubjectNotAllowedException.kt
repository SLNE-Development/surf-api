package dev.slne.surf.nats.rpc.delivery

import dev.slne.surf.nats.InternalNatsApi
import java.io.Serial

/**
 * Records in a dead letter that a persistent RPC named a reply subject outside the
 * `reply-subject-prefixes` of the service.
 *
 * Never thrown. The dead letter carries only the fully qualified name of this class in its
 * `Surf-Error` header, so that name is part of the dead-letter contract. The message text appears
 * only in the responder log. The handler does not run and nothing is published to the reply
 * subject.
 */
@InternalNatsApi
internal class ReplySubjectNotAllowedException(message: String) : RuntimeException(message) {
    companion object {
        @Serial
        private const val serialVersionUID: Long = 6283519047762180341L
    }
}
