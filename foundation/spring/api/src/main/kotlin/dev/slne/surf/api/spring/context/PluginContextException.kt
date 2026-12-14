package dev.slne.surf.api.spring.context

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.io.Serial

/**
 * Thrown when a plugin's context cannot be built.
 *
 * The cause is the failure of the context build; a failure that one of Spring Boot's failure
 * analyzers recognizes arrives as a [ContextFailureAnalyzedException].
 */
class PluginContextException @InternalSurfApi constructor(
    message: String,
    cause: Throwable,
) : RuntimeException(message, cause) {

    private companion object {
        @Serial
        private const val serialVersionUID: Long = 834711852878229440L
    }
}
