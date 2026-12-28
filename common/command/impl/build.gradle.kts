plugins {
    id("surf.module-impl")
    `java-test-fixtures`
}

val velocityBrigadier: Configuration = configurations.create("velocityBrigadier")

dependencies {
    api(projects.surfApiCommandApi)
    implementation(projects.surfApiSpringImpl)

    compileOnly(libs.minestom.brigadier)

    testFixturesImplementation(projects.surfApiCoreApi)

    testImplementation(projects.surfApiCoreApi)
    testImplementation(libs.minestom.brigadier)
    testImplementation(libs.adventure.api)
    testRuntimeOnly(libs.adventure.text.minimessage)
    testRuntimeOnly(libs.adventure.serializer.plain)
    testImplementation(libs.bundles.log4j)
    testRuntimeOnly(libs.flogger)
    testRuntimeOnly(libs.flogger.slf4j.backend)

    velocityBrigadier(libs.velocity.brigadier)
}

val javaComponent = components["java"] as AdhocComponentWithVariants
javaComponent.withVariantsFromConfiguration(configurations.testFixturesApiElements.get()) {
    skip()
}
javaComponent.withVariantsFromConfiguration(configurations.testFixturesRuntimeElements.get()) {
    skip()
}

val velocityBrigadierTest = tasks.register<Test>("velocityBrigadierTest") {
    description = "Runs the tests against Velocity's fork of Brigadier."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs

    val testRuntime = sourceSets.test.get().runtimeClasspath
    classpath = velocityBrigadier + testRuntime.filter { !it.name.startsWith("brigadier-") }
}

tasks.check {
    dependsOn(velocityBrigadierTest)
}

description = "surf-api-command-impl"
