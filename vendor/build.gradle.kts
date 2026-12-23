import ca.stellardrift.gitpatcher.task.GitTask

plugins {
    id("ca.stellardrift.gitpatcher") version "2.0.0"
}

repositories {
    mavenCentral()
}

gitPatcher {
    patchedRepos {
        register("LuckPerms") {
            submodule = "LuckPerms-Upstream"
            target = file("LuckPerms")
            patches = file("LuckPerms-Patches")
        }
        register("R2dbcPool") {
            submodule = "r2dbc-pool-Upstream"
            target = file("r2dbc-pool")
            patches = file("r2dbc-pool-Patches")
        }
    }
}

abstract class PreparePatchedRepo : DefaultTask() {

    @get:Internal
    abstract val repo: DirectoryProperty

    @get:Internal
    abstract val upstream: DirectoryProperty

    @TaskAction
    fun prepare() {
        val repoDir = this.repo.get().asFile
        val commands = mutableListOf<List<String>>()

        if (!repoDir.resolve(".git").isDirectory) {
            repoDir.mkdirs()
            commands += listOf("git", "init", "--quiet")
            commands += listOf(
                "git",
                "remote",
                "add",
                "origin",
                this.upstream.get().asFile.absolutePath,
            )
        }

        commands += listOf("git", "config", "commit.gpgsign", "false")

        for (command in commands) {
            val process = ProcessBuilder(command)
                .directory(repoDir)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor() == 0) { "${command.joinToString(" ")} failed: $output" }
        }
    }

}

/**
 * Lets one gitpatcher task run at a time, because every update task updates all submodules of the
 * repository, and two of them at once can fail while they clone the same one.
 */
abstract class GitLock : BuildService<BuildServiceParameters.None>

val gitLock = gradle.sharedServices.registerIfAbsent("gitLock", GitLock::class) {
    maxParallelUsages = 1
}

tasks.withType<GitTask>().configureEach {
    usesService(gitLock)
}

gitPatcher.patchedRepos.all {
    val repoName = name.replaceFirstChar(Char::uppercase)
    val preparePatchedRepo = tasks.register<PreparePatchedRepo>("prepare${repoName}Repo") {
        repo = target
        upstream = layout.projectDirectory.dir(submodule)
    }

    tasks.named("apply${repoName}Patches") {
        dependsOn(preparePatchedRepo)
    }
}
