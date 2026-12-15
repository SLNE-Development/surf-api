package dev.slne.surf.api.config

import java.io.Serial

/**
 * A failure of a [ConfigHandle] or of [ConfigHandles.open].
 *
 * The subclasses name the phase that failed: [LoadConfigException] when a file cannot be read or
 * migrated, [SerializationConfigException] when a value does not match its configuration class, and
 * [SaveConfigException] when a file cannot be written. Misuse, such as calling a closed handle,
 * throws [IllegalStateException] instead.
 */
sealed class ConfigException(
    message: String,
    cause: Throwable?,
) : RuntimeException(message, cause) {

    companion object {
        @Serial
        private const val serialVersionUID: Long = 4619728355401337205L
    }
}

/**
 * Thrown when a configuration file cannot be read or migrated, or cannot be written while it is
 * opened.
 */
class LoadConfigException(
    message: String,
    cause: Throwable? = null,
) : ConfigException(message, cause) {

    companion object {
        @Serial
        private const val serialVersionUID: Long = 9079792924817337725L
    }
}

/**
 * Thrown when a file or a value does not match its configuration class: a stored value cannot be
 * deserialized, or a value that is about to be written violates a constraint or is refused by a
 * post-processor.
 */
class SerializationConfigException(
    message: String,
    cause: Throwable? = null,
) : ConfigException(message, cause) {

    companion object {
        @Serial
        private const val serialVersionUID: Long = -1667135777002012679L
    }
}

/**
 * Thrown when a configuration file cannot be written after it was opened.
 *
 * The in-memory value and the file keep the state they had before the failed write.
 */
class SaveConfigException(
    message: String,
    cause: Throwable? = null,
) : ConfigException(message, cause) {

    companion object {
        @Serial
        private const val serialVersionUID: Long = 2870139465518226943L
    }
}
