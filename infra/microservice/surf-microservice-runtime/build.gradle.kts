@file:OptIn(ExperimentalAbiValidation::class)

import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    id("dev.slne.surf.api.gradle.standalone")
    `api-validation`
    id("com.github.gmazzo.buildconfig") version "6.0.9"
}

kotlin {
    abiValidation {
        filters {
            exclude {
                annotatedWith.add("dev.slne.surf.microservice.api.InternalMicroserviceApi")
            }
        }
    }
}

surfStandaloneApi {
    allowInternalApi(
        "dev.slne.surf.api.shared.api.util.InternalSurfApi",
        "dev.slne.surf.microservice.api.InternalMicroserviceApi",
    )
}

dependencies {
    api(projects.surfApiMicroservice.surfApiMicroserviceApi)
    implementation(projects.surfApiCommandImpl)
    // JLine comes before spark-standalone-agent, which bundles an older JLine unrelocated
    api(libs.bundles.jline)
    implementation(libs.pearl.console.log4j)
    runtimeOnly(libs.jline.terminal.ffm)
    api(libs.spark.standalone.agent) {
        exclude("org.slf4j")
    }
    api(libs.spring.boot)
    api(libs.spring.boot.autoconfigure)
    api(libs.spring.boot.health)
    implementation(libs.log4j.api)
    runtimeOnly(libs.bundles.log4j)

    testImplementation(testFixtures(projects.surfApiCommandImpl))
    testImplementation(libs.mockk)
}

val checkNoRedisIntegration = tasks.register("checkNoRedisIntegration") {
    description = "Fails if the runtime classpath contains surf-api-redis-spring."
    group = LifecycleBasePlugin.VERIFICATION_GROUP

    val redisComponents = configurations.runtimeClasspath.map { runtimeClasspath ->
        runtimeClasspath.incoming.resolutionResult.allComponents
            .map { component -> component.id.displayName }
            .filter { name -> name.contains("surf-api-redis-spring") }
    }

    doLast {
        val found = redisComponents.get()

        check(found.isEmpty()) {
            "The microservice runtime must not contain surf-api-redis-spring: $found"
        }
    }
}

tasks.check {
    dependsOn(checkNoRedisIntegration)
}

buildConfig {
    packageName("dev.slne.surf.microservice.runtime")
    className("MicroserviceRuntimeBuildConfig")
    useKotlinOutput { internalVisibility = true }

    buildConfigField("VERSION", provider { project.version.toString() })
}
