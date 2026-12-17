package dev.slne.surf.api.gradle.platform

import java.io.Serial

internal class InvalidPluginFileException(message: String) :
    Exception("Invalid plugin file configuration: $message") {

    companion object {
        @Serial
        private const val serialVersionUID: Long = 6283140927465518302L
    }
}

internal fun invalidPluginFile(message: String): Nothing {
    throw InvalidPluginFileException(message)
}
