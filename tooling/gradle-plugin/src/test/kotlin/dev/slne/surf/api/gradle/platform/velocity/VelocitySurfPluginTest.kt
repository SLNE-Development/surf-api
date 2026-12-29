package dev.slne.surf.api.gradle.platform.velocity

import org.gradle.api.internal.project.ProjectInternal
import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertTrue

class VelocitySurfPluginTest {

    @Test
    fun `a velocity project leaves mojang's brigadier off every class path`() {
        val project = ProjectBuilder.builder().build()
        project.plugins.apply(VelocitySurfPlugin::class.java)
        (project as ProjectInternal).evaluate()

        val classPaths = listOf(
            "compileClasspath",
            "runtimeClasspath",
            "testCompileClasspath",
            "testRuntimeClasspath",
        )
        for (name in classPaths) {
            val rules = project.configurations.getByName(name).excludeRules

            assertTrue(
                rules.any { rule -> rule.group == "com.mojang" && rule.module == "brigadier" },
                "$name holds no exclude of brigadier",
            )
        }
    }
}
