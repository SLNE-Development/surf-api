plugins {
    id("surf.module-api")
    `api-validation`
}

dependencies {
    api(projects.surfApiCoreApi)
    api(projects.surfApiInventoryApi)
    api(projects.surfApiConfigApi)

    compileOnlyApi(libs.minestom.server)
    compileOnlyApi(libs.minestom.brigadier)

    compileOnlyApi(libs.adventure.text.minimessage)

    compileOnlyApi(libs.guava)
    compileOnlyApi(libs.bundles.surf.runtime.utils)
    compileOnlyApi(libs.inventory.framework.platform.minestom)

    testImplementation(platform(libs.spring.framework.bom))
    testImplementation(libs.spring.context)
    testImplementation(libs.minestom.server)
    testImplementation(libs.minestom.testing)
    testImplementation(libs.glm)
}

description = "surf-api-minestom-api"

tasks {
    test {
        systemProperty("minestom.inside-test", "true")
        systemProperty("junit.jupiter.execution.timeout.default", "2m")
    }

    shadowJar {
        val relocationPrefix = project.findProperty("relocationPrefix") as String
        relocate("me.devnatan.inventoryframework", "$relocationPrefix.devnatan.inventoryframework")
    }
}
