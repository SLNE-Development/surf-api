package dev.slne.surf.api.spring.context

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.io.Serial

/**
 * Thrown when a context fails to start and one of Spring Boot's failure analyzers recognizes the
 * failure.
 *
 * The message holds the analysis' description and recommended action; the cause is the original
 * failure. A plugin context wraps it in a [PluginContextException]; a root context that hosts an
 * application throws it directly.
 */
class ContextFailureAnalyzedException @InternalSurfApi constructor(
    message: String,
    cause: Throwable,
) : RuntimeException(message, cause) {

    private companion object {
        @Serial
        private const val serialVersionUID: Long = -2304176624510352874L
    }
}
