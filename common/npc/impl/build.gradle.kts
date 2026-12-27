plugins {
    id("surf.module-impl")
    `java-test-fixtures`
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

val javaComponent = components["java"] as AdhocComponentWithVariants
javaComponent.withVariantsFromConfiguration(configurations.testFixturesApiElements.get()) {
    skip()
}
javaComponent.withVariantsFromConfiguration(configurations.testFixturesRuntimeElements.get()) {
    skip()
}

description = "surf-api-npc-impl"
