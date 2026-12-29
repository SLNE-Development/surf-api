plugins {
    `paper-server-test`
}

description = "surf-api-paper-scenario-test"

repositories {
    maven("https://repo.opencollab.dev/main/") {
        name = "opencollab"
        content {
            includeGroup("org.geysermc.mcprotocollib")
            includeGroup("org.cloudburstmc.math")
            includeGroup("com.nukkitx.fastutil")
        }
    }
}

/**
 * The plugin jars only the shutdown tour installs, next to the ones of [serverPlugins].
 */
val tourPlugins = configurations.create("tourPlugins") {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    paperTestImplementation(libs.mcprotocollib)
    paperTestImplementation(libs.adventure.serializer.plain)
    paperTestImplementation(libs.adventure.serializer.gson)

    paperTestCompileOnly(projects.surfApiPaperScenarioProbe)
    paperTestCompileOnly(projects.surfApiPaperScenarioOwner)

    serverPlugins(
        project(path = ":surf-api-paper-scenario-probe", configuration = "shadowRuntimeElements"),
    )
    serverPlugins(
        project(path = ":surf-api-paper-scenario-owner", configuration = "runtimeElements"),
    )

    tourPlugins(
        project(
            path = ":surf-api-nats:surf-api-nats-test:surf-api-nats-test-paper",
            configuration = "shadowRuntimeElements",
        ),
    )
}

/**
 * Starts a real Paper server with surf-api and the probe plugin, and drives it with bots.
 *
 * Not wired into `check` and not wired into `test`: run it by name.
 */
registerPaperServerTest(
    name = "paperScenarioTest",
    description = "Drives bots against a real Paper server and checks what the probe reports.",
)

/**
 * Adds the `tourPlugins` jars to the input file the convention writes, escaped the same way.
 */
tasks.named(WRITE_PAPER_SERVER_TEST_INPUTS) {
    val tourJars = tourPlugins.incoming.files

    inputs.files(tourJars).withPropertyName("tourPluginJars")

    doLast {
        val jars = tourJars.joinToString(File.pathSeparator) { jar ->
            jar.absolutePath.replace("\\", "\\\\")
        }

        outputs.files.singleFile.appendText("tourPlugins=$jars\n")
    }
}
