import dev.slne.surf.api.gradle.util.slneReleases

plugins {
    id("dev.slne.surf.api.gradle.core")
    `api-validation`
}

kotlin {
    explicitApi()
}

surfCoreApi {
    allowInternalApi("dev.slne.surf.nats.InternalNatsApi")
}

dependencies {
    api(projects.surfApiNats.surfApiNatsApi)
}

publishing {
    repositories {
        slneReleases()
    }
}
