import dev.slne.surf.api.shared.internal.nms.NmsVersion
import org.jetbrains.gradle.ext.settings
import org.jetbrains.gradle.ext.taskTriggers
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmExtension

plugins {
    base
    alias(libs.plugins.idea.ext)
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24" apply false
    id("dev.slne.surf.api.generator.nms-module-generator")
}

nmsGenerator {
    referenceVersion = NmsVersion.V26_2
    targetVersion = NmsVersion.V26_3
}

gradle.projectsEvaluated {
    val copyNmsTemplates = subprojects
        .filter { module -> "copyNmsTemplate" in module.tasks.names }
        .map { module -> module.tasks.named("copyNmsTemplate") }

    idea {
        project {
            settings {
                taskTriggers {
                    afterSync(*copyNmsTemplates.toTypedArray())
                }
            }
        }
    }
}

allprojects {
    repositories {
        maven("https://reposilite.slne.dev/public/") {
            name = "slne-repository-public"
            content {
                includeGroupAndSubgroups("dev.slne")
                includeGroup("com.github.retrooper")
                includeGroup("com.velocityctd")
                includeGroup("me.clip")
                includeModule("me.lucko", "spark-common")
                includeModule("me.lucko", "spark-standalone-agent")
                includeModule("net.kyori", "adventure-text-feature-pagination")
            }
        }
        mavenCentral()
        exclusiveContent {
            forRepository {
                maven("https://repo.wyck.dev/snapshots/") { name = "wyck-snapshots" }
            }
            filter { includeGroup("dev.wyck") }
        }
        exclusiveContent {
            forRepository {
                maven("https://repo.opencollab.dev/maven-releases/") {
                    name = "opencollab-releases"
                }
            }
            filter { includeGroup("org.geysermc.configurate") }
        }
        maven("https://repo.papermc.io/repository/maven-public/") {
            name = "papermc"
            content {
                includeGroupAndSubgroups("io.papermc")
                includeGroupAndSubgroups("ca.spottedleaf")
                includeGroup("com.mojang")
                includeGroup("com.velocitypowered")
                includeGroup("me.lucko")
                includeGroup("net.fabricmc")
                includeGroup("net.md-5")
            }
        }
    }

    configurations.all {
        if (name == "compileOnly") {
            return@all
        }

        dependencies.remove(project.dependencies.gradleApi())
        dependencies.remove(project.dependencies.gradleTestKit())
    }
}

val surfGroup = findProperty("group") as String
val surfVersion = findProperty("version") as String +
    if ((findProperty("snapshot") as String).toBooleanStrict()) "-SNAPSHOT" else ""
val modulePaths = subprojects
    .filter { it.subprojects.isEmpty() }
    .associate { it.name to it.path }

/**
 * Whether the project at [path] publishes its shaded jar as its `shadow` publication.
 *
 * Such a module's coordinate resolves to that jar outside this build, so code depending on it by
 * coordinate may import the packages it relocates.
 */
fun publishesShadedJar(path: String): Boolean {
    val publications = project(path).extensions.findByType<PublishingExtension>()?.publications

    return publications?.findByName("shadow") != null
}

val protobufSerializationVersion = libs.versions.kotlinx.protobuf.get()

allprojects {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlinx" &&
                requested.name.startsWith("kotlinx-serialization-protobuf")
            ) {
                useVersion(protobufSerializationVersion)
                because("the version catalog pins kotlinx-protobuf")
            }
        }
    }
}

allprojects {
    // The surf Gradle plugins and the infra builds request this build's modules by coordinate, as a
    // downstream project would (`dev.slne.surf.api:surf-api-paper:<version>`). Inside this build
    // those resolve to the projects instead of a published release, in the variant that release
    // has.
    configurations.configureEach {
        resolutionStrategy.dependencySubstitution {
            val substitutions = this
            all {
                val requested = requested as? ModuleComponentSelector ?: return@all
                if (requested.group != surfGroup) return@all
                val path = modulePaths[requested.module] ?: return@all

                val target = substitutions.project(path)

                if (publishesShadedJar(path)) {
                    useTarget(
                        substitutions.variant(target) {
                            attributes {
                                attribute(
                                    Bundling.BUNDLING_ATTRIBUTE,
                                    objects.named(Bundling.SHADOWED),
                                )
                            }
                        },
                    )
                } else {
                    useTarget(target)
                }
            }
        }
    }
}

// The Gradle plugin is an included build, which root lifecycle tasks do not reach on their own.
for (publishTask in listOf("publish", "publishToMavenLocal")) {
    tasks.register(publishTask) {
        group = PublishingPlugin.PUBLISH_TASK_GROUP
        description = "Publishes the included build surf-api-gradle-plugin."
        dependsOn(gradle.includedBuild("gradle-plugin").task(":$publishTask"))
    }
}

tasks.named(LifecycleBasePlugin.CHECK_TASK_NAME) {
    dependsOn(gradle.includedBuild("gradle-plugin").task(":check"))
}

// The imported infra builds share this build's coordinates. Their modules do not apply
// core-convention, which sets them for every other module.
val infraDir = file("infra")
subprojects.filter { it.projectDir.startsWith(infraDir) }.forEach { infraProject ->
    infraProject.group = surfGroup
    infraProject.version = surfVersion
}

// The microservice plugin requests the microservice modules as `<major>.+`. A module of this build
// that applies it publishes the versions it resolved to, which are those of this build.
subprojects {
    plugins.withId("dev.slne.surf.api.gradle.microservice") {
        pluginManager.withPlugin("maven-publish") {
            extensions.configure<PublishingExtension> {
                publications.withType<MavenPublication>().configureEach {
                    versionMapping {
                        allVariants { fromResolutionResult() }
                    }
                }
            }
        }
    }
}

subprojects {
    // Every module with an ABI dump, whichever way it enables validation, checks its dump for
    // nested classes of excluded internal classes.
    val dumps = layout.projectDirectory.dir("api")

    if (dumps.asFile.isDirectory) {
        val checkAbiDumpNesting = tasks.register<CheckAbiDumpNesting>("checkAbiDumpNesting") {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            description =
                "Fails when an ABI dump lists a nested class of an excluded internal class."
            this.dumps.from(
                fileTree(dumps) {
                    include("*.api")
                    exclude("*.klib.api")
                },
            )
        }
        plugins.withType<LifecycleBasePlugin> {
            tasks.named("check") { dependsOn(checkAbiDumpNesting) }
        }
    }

    afterEvaluate {
        extensions.findByType<KotlinJvmExtension>()?.apply {
            compilerOptions {
                optIn.add("dev.slne.surf.api.shared.api.util.InternalSurfApi")
                optIn.add("dev.slne.surf.api.shared.api.util.PublishedSurfApi")
                freeCompilerArgs.add("-Xcontext-parameters")
                jvmDefault = JvmDefaultMode.NO_COMPATIBILITY
            }
        }
    }
}
