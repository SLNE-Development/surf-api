plugins {
    id("surf.module-impl")
    id("surf.nms-shared-26")
    id("io.papermc.paperweight.userdev") apply true
}

kotlin {
    compilerOptions {
        optIn.add("dev.slne.surf.api.paper.visualizer.visualizer.ExperimentalVisualizerApi")
    }
}

dependencies {
    api(projects.surfApiPaperNmsApi)
    api(projects.surfApiCoreImpl)

    paperweight.paperDevBundle("26.3.build.+")

    compileOnly(libs.fastutil)

    compileOnly(libs.placeholder.api)

    testImplementation(projects.surfApiPaperApi)
    testRuntimeOnly(libs.flogger)
    testRuntimeOnly(libs.flogger.slf4j.backend)
}

configurations.all {
    exclude(group = "org.spigotmc", module = "spigot-api")
}
