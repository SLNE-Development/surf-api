plugins {
    id("surf.module-impl")
    kotlin("kapt")
    id("com.github.gmazzo.buildconfig") version "6.1.2"
}

dependencies {
    api(projects.surfApiCoreImpl)
    api(projects.surfApiVelocityApi)
    implementation(projects.surfApiCommandImpl)
    implementation(shadowed(projects.surfApiRedis.surfApiRedisSpring))
    implementation(projects.surfApiNats.surfApiNatsCore)
    implementation(projects.surfApiNats.surfApiNatsSpring)
    implementation(libs.bundles.surf.runtime.utils)
    implementation(libs.aide.reflection)
    implementation(libs.commandapi.velocity.kotlin)
    runtimeOnly(libs.flogger.slf4j.backend)
    kapt(libs.velocity.api)
    compileOnly(libs.velocity.proxy.ctd)

    testImplementation(libs.velocity.api)
    testImplementation(libs.velocity.proxy.ctd) {
        isTransitive = false
    }
    testRuntimeOnly(platform(libs.netty.bom))
    testRuntimeOnly(libs.netty.common)
    testRuntimeOnly(libs.log4j.api)
    testRuntimeOnly(libs.lmbda)
    testRuntimeOnly(libs.commandapi.core)
}

configurations.configureEach {
    exclude(group = "com.mojang", module = "brigadier")
}

tasks {
    shadowJar {
        mergeSpringRegistries()
        excludeSpringBootLogging()
        relocateNats()
    }

    test {
        inputs.file(layout.projectDirectory.file("../VELOCITY-CTD.md"))
            .withPropertyName("velocityCtdList")
            .withPathSensitivity(PathSensitivity.RELATIVE)
    }
}

val checkContextContributors = tasks.register<CheckShadowServiceFile>("checkContextContributors") {
    group = "verification"
    description = "Checks that the shadow jar lists all bundled ContextContributors."
    jar.set(tasks.shadowJar.flatMap { it.archiveFile })
    service.set("dev.slne.surf.api.spring.context.ContextContributor")
    expectedProviders.addAll(
        "dev.slne.surf.api.config.impl.handle.SurfConfigContributor",
        "dev.slne.surf.api.core.server.impl.reflection.ReflectionProxyContributor",
        "dev.slne.surf.api.nats.NatsContextContributor",
        "dev.slne.surf.api.redis.RedisContextContributor",
    )
}

tasks.check { dependsOn(checkContextContributors) }

val checkShadowJarExcludes = tasks.register<CheckShadowJarExcludes>("checkShadowJarExcludes") {
    group = "verification"
    description = "Checks that the shadow jar bundles no Brigadier."
    jar.set(tasks.shadowJar.flatMap { it.archiveFile })
    excludedPackages.add("com/mojang/brigadier")
}

tasks.check { dependsOn(checkShadowJarExcludes) }

description = "surf-api-velocity-impl"

kapt {
    keepJavacAnnotationProcessors = true
}

buildConfig {
    packageName("dev.slne.surf.api.velocity.server.generated")
    buildConfigField("VERSION", project.version.toString())
}