package dev.slne.surf.api.gradle.platform.common

import dev.slne.surf.api.gradle.generated.Constants
import org.gradle.api.Project

/**
 * Resolves `kotlinx-serialization-protobuf` to the version the surf-api runtime ships, in every
 * configuration of this project, whichever version a dependency or the project requires.
 *
 * The `kotlinx-serialization-bom` that the other serialization modules depend on raises it to their
 * version otherwise.
 */
internal fun Project.pinProtobufSerialization() {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlinx" &&
                requested.name.startsWith("kotlinx-serialization-protobuf")
            ) {
                useVersion(Constants.KOTLINX_PROTOBUF_VERSION)
                because("surf-api ships this version")
            }
        }
    }
}
