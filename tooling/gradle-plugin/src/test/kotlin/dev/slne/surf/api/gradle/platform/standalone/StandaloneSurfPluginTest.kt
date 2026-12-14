package dev.slne.surf.api.gradle.platform.standalone

import dev.slne.surf.api.gradle.generated.Constants
import dev.slne.surf.api.gradle.platform.SurfApiPlatform
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.kotlin.dsl.getByType
import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StandaloneSurfPluginTest {

    private val version = Constants.SURF_API_VERSION
    private val redisSpring = "dev.slne.surf.api:surf-api-redis-spring:$version"
    private val redisApi = "dev.slne.surf.api:surf-api-redis-api:$version"

    private fun evaluatedProject(configure: StandaloneSurfExtension.() -> Unit = {}): Project {
        val project = ProjectBuilder.builder().build()
        project.plugins.apply(StandaloneSurfPlugin::class.java)
        project.extensions.getByType<StandaloneSurfExtension>().configure()
        (project as ProjectInternal).evaluate()

        return project
    }

    private fun Project.dependencyNotations(configuration: String): List<String> {
        return configurations.getByName(configuration).dependencies
            .map { dependency -> "${dependency.group}:${dependency.name}:${dependency.version}" }
    }

    @Test
    fun `a standalone project carries no Redis integration by default`() {
        val project = evaluatedProject()

        for (configuration in listOf("api", "implementation", "runtimeOnly", "compileOnly")) {
            val notations = project.dependencyNotations(configuration)

            assertFalse(redisSpring in notations, "$configuration holds surf-api-redis-spring")
            assertFalse(redisApi in notations, "$configuration holds surf-api-redis-api")
        }
    }

    @Test
    fun `withSurfRedis puts the Redis integration on the runtime of a standalone project`() {
        val project = evaluatedProject { withSurfRedis() }

        assertTrue(redisSpring in project.dependencyNotations("api"))
        assertFalse(redisApi in project.dependencyNotations("compileOnly"))
    }

    @Test
    fun `withSurfRedis leaves the platform dependency of a standalone project in place`() {
        val project = evaluatedProject { withSurfRedis() }

        assertEquals(
            listOf(SurfApiPlatform.STANDALONE.dependency),
            project.dependencyNotations("api").filter { notation -> "redis" !in notation },
        )
    }
}
