plugins {
    id("surf.module-impl")
    `api-validation`
}

dependencies {
    api(projects.surfApiCoreImpl)

    api(libs.bundles.adventure)

    api(libs.guava)
    api(libs.bundles.surf.runtime.utils)
    implementation(libs.packetevents.netty.common)
    runtimeOnly(platform(libs.netty.bom))
    runtimeOnly(libs.netty.buffer)
    runtimeOnly(libs.netty.common)
    runtimeOnly(libs.flogger.slf4j.backend)
    runtimeOnly(libs.minestom.brigadier)
}

tasks.shadowJar {
    mergeSpringRegistries()
}

val checkSpringFactories = tasks.register<CheckShadowSpringFactories>("checkSpringFactories") {
    group = "verification"
    description = "Checks that the shadow jar keeps every bundled spring.factories entry."
    jar.set(tasks.shadowJar.flatMap { it.archiveFile })
    bundledJars.from(configurations.runtimeClasspath)
}

tasks.check { dependsOn(checkSpringFactories) }
