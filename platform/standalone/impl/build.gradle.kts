plugins {
    id("surf.module-impl")
    `api-validation`
}

dependencies {
    api(projects.surfApiCoreImpl)

    api(libs.bundles.adventure)

    api(libs.guava)
    api(libs.bundles.surf.runtime.utils)
    implementation(libs.packetevents.netty.common)
    runtimeOnly(platform(libs.netty.bom))
    runtimeOnly(libs.netty.buffer)
    runtimeOnly(libs.netty.common)
    runtimeOnly(libs.flogger.slf4j.backend)
}
