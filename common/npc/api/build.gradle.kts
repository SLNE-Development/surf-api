plugins {
    id("surf.module-api")
    `api-validation`
}

dependencies {
    api(projects.surfApiEventApi)
    api(projects.surfApiMessagesApi)
    api(projects.surfApiSerializationApi)
    api(projects.surfApiSpringApi)

    compileOnlyApi(libs.adventure.api)

    testImplementation(libs.kotlin.serialization.json)
    testImplementation(libs.spongepowered.math)
}

description = "surf-api-npc-api"
