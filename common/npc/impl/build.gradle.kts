plugins {
    id("surf.module-impl")
}

dependencies {
    api(projects.surfApiNpcApi)
    implementation(projects.surfApiSpringImpl)

    testImplementation(libs.adventure.api)
    testImplementation(libs.bundles.log4j)
    testRuntimeOnly(libs.flogger)
    testRuntimeOnly(libs.flogger.slf4j.backend)
    testRuntimeOnly(libs.kotlin.serialization.json)
}

description = "surf-api-npc-impl"
