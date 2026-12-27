plugins {
    id("surf.module-impl")
}

val velocityBrigadier: Configuration = configurations.create("velocityBrigadier")

dependencies {
    api(projects.surfApiCommandApi)
    implementation(projects.surfApiSpringImpl)

    compileOnly(libs.minestom.brigadier)

    testImplementation(libs.minestom.brigadier)
    testImplementation(libs.adventure.api)
    testRuntimeOnly(libs.adventure.text.minimessage)
    testRuntimeOnly(libs.adventure.serializer.plain)
    testImplementation(libs.bundles.log4j)
    testRuntimeOnly(libs.flogger)
    testRuntimeOnly(libs.flogger.slf4j.backend)

    velocityBrigadier(libs.velocity.brigadier)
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
