plugins {
    `core-convention`

    id("dev.slne.surf.api.gradle.paper-plugin")
    id("io.papermc.paperweight.userdev")
}

description = "surf-api-paper-scenario-probe"

dependencies {
    compileOnlyApi(projects.surfApiPaperApi)

    compileOnly(shadowed(projects.surfApiRedis.surfApiRedisApi))
    compileOnly(projects.surfApiNpcImpl)
    implementation(
        project(path = ":surf-api-npc-impl", configuration = "testFixturesRuntimeElements"),
    ) {
        isTransitive = false
    }
    paperweight.paperDevBundle(libs.paper.api.get().version)
}

surfPaperPluginApi {
    authors.addAll("SLNE Development Team")
    allowInternalApi("dev.slne.surf.api.shared.api.util.InternalSurfApi")
}

paper {
    name = "SurfScenarioProbe"
    description = "Answers the requests of surf-api's bot-driven Paper scenario tests"
}
