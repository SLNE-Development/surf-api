import java.util.*

pluginManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven("https://reposilite.slne.dev/public/") { name = "slne-repository-public" }
            }
            filter { includeGroupAndSubgroups("dev.slne") }
        }
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "surf-api-gradle-plugin"

// An included build does not read the gradle.properties of the build that includes it, so the
// properties the build script depends on (group, version, javaVersion, ...) are taken from the main
// build. Properties given with -P win, but only when surf-api is the root build: -P does not reach
// the modules of a build that another build includes, so such a root build gets no say here either.
val mainProperties = Properties().apply {
    rootDir.resolve("../../gradle.properties").reader().use(::load)
}

gradle.beforeProject {
    val parent = gradle.parent
    val overrides = if (parent?.parent == null) {
        (parent ?: gradle).startParameter.projectProperties
    } else {
        emptyMap()
    }

    for ((key, mainValue) in mainProperties) {
        val name = key as String
        val value = overrides[name] ?: mainValue

        // Same as Gradle does for gradle.properties: built-in properties such as group and version
        // are assigned, all others become extra properties.
        if (hasProperty(name)) {
            setProperty(name, value)
        } else {
            extensions.extraProperties[name] = value
        }
    }
}
