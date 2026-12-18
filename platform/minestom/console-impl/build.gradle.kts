plugins {
    id("surf.module-impl")
    `api-validation`
}

dependencies {
    api(projects.surfApiMinestomImpl)
    compileOnlyApi(libs.minestom.server)
    api(libs.pearl.console.log4j)
    api(libs.log4j.core)
    runtimeOnly(libs.jline.terminal.ffm)

    testImplementation(libs.minestom.server)
}

description = "surf-api-minestom-console-impl"
