package dev.slne.surf.api.gradle.util

import org.gradle.api.artifacts.dsl.RepositoryHandler
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import org.gradle.kotlin.dsl.maven

public const val DEFAULT_USERNAME_ENV_PRIVATE: String = "SLNE_PRIVATE_REPO_USERNAME"
public const val DEFAULT_PASSWORD_ENV_PRIVATE: String = "SLNE_PRIVATE_REPO_PASSWORD"

public const val DEFAULT_USERNAME_RELEASES: String = "SLNE_RELEASES_REPO_USERNAME"
public const val DEFAULT_PASSWORD_RELEASES: String = "SLNE_RELEASES_REPO_PASSWORD"

public inline fun RepositoryHandler.slnePublic(
    crossinline block: MavenArtifactRepository.() -> Unit = {},
): MavenArtifactRepository {
    return maven("https://reposilite.slne.dev/public/") {
        name = "slne-repository-public"
        block()
    }
}

public inline fun RepositoryHandler.canvasMaven(
    crossinline block: MavenArtifactRepository.() -> Unit = {},
): MavenArtifactRepository {
    return maven("https://maven.canvasmc.io/snapshots") {
        name = "Canvas"
        block()
    }
}

public inline fun RepositoryHandler.minestomSnapshots(
    crossinline block: MavenArtifactRepository.() -> Unit = {},
): MavenArtifactRepository {
    return maven("https://central.sonatype.com/repository/maven-snapshots/") {
        name = "minestom-snapshots"
        mavenContent {
            snapshotsOnly()
            includeGroup("net.minestom")
        }
        block()
    }
}

public inline fun RepositoryHandler.geyserConfigurate(
    crossinline block: MavenArtifactRepository.() -> Unit = {},
): MavenArtifactRepository {
    return maven("https://repo.opencollab.dev/maven-releases/") {
        name = "opencollab-releases"
        content { includeGroup("org.geysermc.configurate") }
        block()
    }
}

public inline fun RepositoryHandler.slneReleases(
    crossinline block: MavenArtifactRepository.() -> Unit = {},
): MavenArtifactRepository {
    return maven("https://reposilite.slne.dev/releases/") {
        name = "slne-repository-releases"
        credentials {
            username = System.getenv(DEFAULT_USERNAME_RELEASES)
            password = System.getenv(DEFAULT_PASSWORD_RELEASES)
        }

        block()
    }
}

public inline fun RepositoryHandler.slnePrivate(
    crossinline block: MavenArtifactRepository.() -> Unit = {},
): MavenArtifactRepository {
    return maven("https://reposilite.slne.dev/private/") {
        name = "slne-repository-private"
        credentials {
            username = System.getenv(DEFAULT_USERNAME_ENV_PRIVATE)
            password = System.getenv(DEFAULT_PASSWORD_ENV_PRIVATE)
        }
        block()
    }
}