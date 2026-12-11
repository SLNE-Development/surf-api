package dev.slne.surf.api.gradle.platform

import dev.slne.surf.api.gradle.generated.Constants
import dev.slne.surf.microservice.gradle.testkit.TestBuild
import org.gradle.api.initialization.resolve.RepositoriesMode
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInfo
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * Applies the platform plugins through TestKit, offline, to builds whose only repository is
 * declared in `settings.gradle`, and resolves a surf-api coordinate that only that repository
 * holds.
 */
class SettingsRepositoriesBuildTest {

    private data class Platform(val id: String, val extension: String, val configure: String = "")

    private val platforms = listOf(
        Platform(id = "core", extension = "surfCoreApi"),
        Platform(
            id = "paper-plugin",
            extension = "surfPaperPluginApi",
            configure = "useCanvasMc()",
        ),
        Platform(id = "paper-raw", extension = "surfRawPaperApi", configure = "useCanvasMc()"),
        Platform(id = "standalone", extension = "surfStandaloneApi"),
        Platform(id = "velocity", extension = "surfVelocityApi"),
        Platform(id = "minestom", extension = "surfMinestomApi"),
        Platform(
            id = "minestom-server",
            extension = "surfMinestomServerApi",
            configure = "mainClass('demo.Main')",
        ),
    )

    private val paperPlugin = platforms.first { platform -> platform.id == "paper-plugin" }

    private fun project(name: String, platform: Platform, mode: RepositoriesMode): TestBuild {
        val version = Constants.SURF_API_VERSION
        val coordinates = "dev.slne.surf.api:surf-api-core:$version"
        val artifact = "dev/slne/surf/api/surf-api-core/$version/surf-api-core-$version"

        return TestBuild.create(name, withSurfApi = true).apply {
            file(
                "stub-repository/$artifact.pom",
                """
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>dev.slne.surf.api</groupId>
                    <artifactId>surf-api-core</artifactId>
                    <version>$version</version>
                </project>
                """,
            )
            jar("stub-repository/$artifact.jar", "stub.txt" to "settings repository")
            file(
                "settings.gradle",
                """
                rootProject.name = 'demo'
                dependencyResolutionManagement {
                    repositoriesMode = RepositoriesMode.${mode.name}
                    repositories { maven { url = uri('stub-repository') } }
                }
                """,
            )
            file("gradle.properties", "kotlin.stdlib.default.dependency=false")
            script(
                """
                plugins { id 'dev.slne.surf.api.gradle.${platform.id}' }
                ${platform.extension} {
                    ${platform.configure}
                }
                tasks.register('resolveSurfApi') {
                    def surfApi = configurations.detachedConfiguration(
                        dependencies.create('$coordinates'),
                    )
                    doLast {
                        surfApi.files.each { file -> println('resolved=' + file.name) }
                    }
                }
                tasks.register('printProjectRepositories') {
                    def names = repositories.collect { repository -> repository.name }
                    doLast { println('repositories=' + names) }
                }
                """,
            )
        }
    }

    private fun assertResolvesFromSettings(
        name: String,
        platform: Platform,
        mode: RepositoriesMode,
    ) {
        val output = project(name, platform, mode).run("resolveSurfApi", "--quiet").output

        assertContains(output, "resolved=surf-api-core-${Constants.SURF_API_VERSION}.jar")
    }

    @Test
    fun `settings repository is used while projects are preferred`(info: TestInfo) {
        assertResolvesFromSettings(info.displayName, paperPlugin, RepositoriesMode.PREFER_PROJECT)
    }

    @Test
    fun `settings repository is used while settings are preferred`(info: TestInfo) {
        assertResolvesFromSettings(info.displayName, paperPlugin, RepositoriesMode.PREFER_SETTINGS)
    }

    @Test
    fun `plugin repositories do not fail a build that forbids project repositories`(
        info: TestInfo,
    ) {
        assertResolvesFromSettings(
            info.displayName,
            paperPlugin,
            RepositoriesMode.FAIL_ON_PROJECT_REPOS,
        )
    }

    @TestFactory
    fun `no platform plugin adds a project repository`(): List<DynamicTest> {
        return platforms.map { platform ->
            DynamicTest.dynamicTest(platform.id) {
                val build = project(
                    "no repository ${platform.id}",
                    platform,
                    RepositoriesMode.PREFER_PROJECT,
                )

                val output = build.run("printProjectRepositories", "--quiet").output

                assertEquals(
                    "repositories=[]",
                    output.lines().first { line -> line.startsWith("repositories=") },
                )
            }
        }
    }
}
