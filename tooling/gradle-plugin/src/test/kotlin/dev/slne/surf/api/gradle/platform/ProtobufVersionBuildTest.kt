package dev.slne.surf.api.gradle.platform

import dev.slne.surf.api.gradle.generated.Constants
import dev.slne.surf.microservice.gradle.testkit.TestBuild
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInfo
import kotlin.test.assertEquals

/**
 * Applies surf plugins through TestKit, offline, and resolves a newer release of
 * `kotlinx-serialization-protobuf`, as the `kotlinx-serialization-bom` of the other serialization
 * modules requires it.
 */
class ProtobufVersionBuildTest {

    private fun resolvedProtobufJars(name: String, plugins: String): List<String> {
        val build = TestBuild.create(name, withSurfApi = true)
        val modules = listOf("kotlinx-serialization-protobuf", "kotlinx-serialization-protobuf-jvm")

        for (module in modules) {
            for (version in listOf(Constants.KOTLINX_PROTOBUF_VERSION, NEWER_VERSION)) {
                val directory = "stub-repository/org/jetbrains/kotlinx/$module/$version"
                build.file(
                    "$directory/$module-$version.pom",
                    """
                    <project>
                        <modelVersion>4.0.0</modelVersion>
                        <groupId>org.jetbrains.kotlinx</groupId>
                        <artifactId>$module</artifactId>
                        <version>$version</version>
                    </project>
                    """,
                )
                build.jar("$directory/$module-$version.jar", "version.txt" to version)
            }
        }

        build.file(
            "settings.gradle",
            """
            rootProject.name = 'demo'
            dependencyResolutionManagement {
                repositories { maven { url = uri('stub-repository') } }
            }
            """,
        )
        build.file("gradle.properties", "kotlin.stdlib.default.dependency=false")
        build.script(
            """
            plugins { $plugins }
            def protobuf = configurations.create('protobuf')
            ${modules.joinToString("; ") { "dependencies.add('protobuf', '${notation(it)}')" }}
            tasks.register('resolveProtobuf') {
                doLast {
                    protobuf.files.each { file -> println('resolved=' + file.name) }
                }
            }
            """,
        )

        return build.run("resolveProtobuf", "--quiet").output
            .lines()
            .filter { it.startsWith("resolved=") }
            .map { it.removePrefix("resolved=") }
            .sorted()
    }

    private fun notation(module: String): String {
        return "org.jetbrains.kotlinx:$module:$NEWER_VERSION"
    }

    private fun shippedJars(): List<String> {
        return listOf(
            "kotlinx-serialization-protobuf-${Constants.KOTLINX_PROTOBUF_VERSION}.jar",
            "kotlinx-serialization-protobuf-jvm-${Constants.KOTLINX_PROTOBUF_VERSION}.jar",
        ).sorted()
    }

    @Test
    fun `a surf project resolves the protobuf version the runtime ships`(info: TestInfo) {
        val jars = resolvedProtobufJars(info.displayName, "id 'dev.slne.surf.api.gradle.core'")

        assertEquals(shippedJars(), jars)
    }

    @Test
    fun `a microservice without a surf platform resolves it as well`(info: TestInfo) {
        val jars = resolvedProtobufJars(
            info.displayName,
            "id 'java-library'; id 'dev.slne.surf.api.gradle.microservice'",
        )

        assertEquals(shippedJars(), jars)
    }

    @Test
    fun `a NATS project without a surf platform resolves it as well`(info: TestInfo) {
        val jars = resolvedProtobufJars(
            info.displayName,
            "id 'java-library'; id 'dev.slne.surf.api.gradle.nats'",
        )

        assertEquals(shippedJars(), jars)
    }

    private companion object {
        const val NEWER_VERSION = "99.0.0"
    }
}
