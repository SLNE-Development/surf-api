@file:OptIn(ExperimentalAbiValidation::class)

import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    id("dev.slne.surf.api.gradle.core")
    `api-validation`
}

surfCoreApi {
    allowInternalApi(
        "dev.slne.surf.microservice.api.InternalMicroserviceApi",
        "dev.slne.surf.nats.InternalNatsApi",
    )
}

kotlin {
    explicitApi()

    abiValidation {
        filters {
            exclude {
                annotatedWith.add("dev.slne.surf.microservice.api.InternalMicroserviceApi")
            }
        }
    }
}

dependencies {
    api(projects.surfApiMicroservice.surfApiMicroserviceReliability)
    compileOnly(shadowed(projects.surfApiDatabaseR2dbc))
    compileOnly(projects.surfApiNats.surfApiNatsApi)
}
