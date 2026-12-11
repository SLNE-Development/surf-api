package dev.slne.surf.api.gradle.platform

import dev.slne.surf.microservice.gradle.testkit.TestBuild
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInfo
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Applies the core platform through TestKit, offline, and resolves GeyserMC's Configurate core
 * together with the upstream module of the same capability, as a Paper dev bundle brings it.
 */
class ConfigurateCapabilityBuildTest {

    private fun project(name: String): TestBuild {
        val geyserDirectory = "stub-repository/org/geysermc/configurate/configurate-core/4.3.0"
        val upstreamDirectory = "stub-repository/org/spongepowered/configurate-core/4.2.0"

        return TestBuild.create(name, withSurfApi = true).apply {
            file(
                "$geyserDirectory/configurate-core-4.3.0.pom",
                """
                <project>
                    <!-- do_not_remove: published-with-gradle-metadata -->
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.geysermc.configurate</groupId>
                    <artifactId>configurate-core</artifactId>
                    <version>4.3.0</version>
                </project>
                """,
            )
            file(
                "$geyserDirectory/configurate-core-4.3.0.module",
                """
                {
                  "formatVersion": "1.1",
                  "component": {
                    "group": "org.geysermc.configurate",
                    "module": "configurate-core",
                    "version": "4.3.0"
                  },
                  "variants": [
                    {
                      "name": "apiElements",
                      "capabilities": [
                        {
                          "group": "org.geysermc.configurate",
                          "name": "configurate-core",
                          "version": "4.3.0"
                        },
                        {
                          "group": "org.spongepowered",
                          "name": "configurate-core",
                          "version": "4.3.0"
                        }
                      ],
                      "files": [
                        {
                          "name": "configurate-core-4.3.0.jar",
                          "url": "configurate-core-4.3.0.jar"
                        }
                      ]
                    }
                  ]
                }
                """,
            )
            jar("$geyserDirectory/configurate-core-4.3.0.jar", "fork.txt" to "GeyserMC")
            file(
                "$upstreamDirectory/configurate-core-4.2.0.pom",
                """
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.spongepowered</groupId>
                    <artifactId>configurate-core</artifactId>
                    <version>4.2.0</version>
                </project>
                """,
            )
            jar("$upstreamDirectory/configurate-core-4.2.0.jar", "upstream.txt" to "Sponge")
            file(
                "settings.gradle",
                """
                rootProject.name = 'demo'
                dependencyResolutionManagement {
                    repositories { maven { url = uri('stub-repository') } }
                }
                """,
            )
            file("gradle.properties", "kotlin.stdlib.default.dependency=false")
            script(
                """
                plugins { id 'dev.slne.surf.api.gradle.core' }
                surfCoreApi { }
                def configurate = configurations.create('configurate')
                dependencies.add('configurate', 'org.geysermc.configurate:configurate-core:4.3.0')
                dependencies.add('configurate', 'org.spongepowered:configurate-core:4.2.0')
                tasks.register('resolveConfigurate') {
                    doLast {
                        configurate.files.each { file -> println('resolved=' + file.name) }
                    }
                }
                """,
            )
        }
    }

    @Test
    fun `the GeyserMC fork wins over the upstream module of the same capability`(info: TestInfo) {
        val output = project(info.displayName).run("resolveConfigurate", "--quiet").output

        assertContains(output, "resolved=configurate-core-4.3.0.jar")
        assertFalse("configurate-core-4.2.0.jar" in output)
    }
}
