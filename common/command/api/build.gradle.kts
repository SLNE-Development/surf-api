plugins {
    id("surf.module-api")
    `api-validation`
}

dependencies {
    api(projects.surfApiMessagesApi)

    compileOnlyApi(libs.adventure.api)
    compileOnlyApi(libs.minestom.brigadier)
    compileOnlyApi(libs.bundles.kotlin.coroutines)

    testImplementation(libs.kotlin.compiler)
    testImplementation(libs.adventure.text.minimessage)
    testRuntimeOnly(libs.adventure.serializer.plain)
}

description = "surf-api-command-api"
