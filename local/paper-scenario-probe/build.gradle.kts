plugins {
    `core-convention`

    id("dev.slne.surf.api.gradle.paper-plugin")
    id("io.papermc.paperweight.userdev")
}

description = "surf-api-paper-scenario-probe"

dependencies {
    compileOnlyApi(projects.surfApiPaperApi)

    compileOnly(shadowed(projects.surfApiRedis.surfApiRedisApi))
    paperweight.paperDevBundle(libs.paper.api.get().version)
}

surfPaperPluginApi {
    authors.addAll("SLNE Development Team")
}

paper {
    name = "SurfScenarioProbe"
    description = "Answers the requests of surf-api's bot-driven Paper scenario tests"
}
