import dev.slne.surf.api.generator.nms.NmsVersion
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmExtension

plugins {
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24" apply false
    id("dev.slne.surf.api.generator.nms-module-generator")
}

nmsGenerator {
    referenceVersion = NmsVersion.V26_3
    targetVersion = NmsVersion.V26_4
    transformations {
        replaceCode(
            "MinecraftServer.getServer().createCommandSourceStack()\n            .withLevel(worldNMS)",
            "MinecraftServer.getServer().createCommandSourceStack(worldNMS)",
        )
        transformFile("V26_3CommandSendPacketBlockerListenerImpl.kt") { source ->
            source
                .replace("import com.mojang.brigadier.tree.ArgumentCommandNode\n", "")
                .replace("import net.minecraft.resources.Identifier\n", "")
                .replace(
                    "        override fun suggestionId(p0: ArgumentCommandNode<CommandSourceStack, *>): Identifier? {\n" +
                        "            return null\n        }\n\n",
                    "",
                )
                .replace("p0: CommandNode<CommandSourceStack>", "node: CommandNode<out CommandSourceStack>")
                .trimEnd() + "\n"
        }
    }
}


allprojects {
    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://central.sonatype.com/repository/maven-snapshots/") {
            name = "minestom-snapshots"
            mavenContent {
                snapshotsOnly()
                includeGroup("net.minestom")
            }
        }
        maven("https://repo.wyck.dev/snapshots/")
    }

    configurations.all {
        if (name == "compileOnly") {
            return@all
        }

        dependencies.remove(project.dependencies.gradleApi())
        dependencies.remove(project.dependencies.gradleTestKit())
    }
}

subprojects {
    afterEvaluate {
        extensions.findByType<KotlinJvmExtension>()?.apply {
            compilerOptions {
                optIn.add("dev.slne.surf.api.shared.api.util.InternalSurfApi")
                freeCompilerArgs.add("-Xcontext-parameters")
            }
        }
    }
}