plugins {
    id("surf.module-impl")
}

dependencies {
    api(projects.surfApiNpcApi)

    testImplementation(libs.adventure.api)
    testRuntimeOnly(libs.kotlin.serialization.json)
}

description = "surf-api-npc-impl"
