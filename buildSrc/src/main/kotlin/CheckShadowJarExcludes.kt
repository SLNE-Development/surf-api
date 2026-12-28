import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.*
import java.io.File
import java.util.zip.ZipFile

private val VERSION_DIRECTORY = Regex("^META-INF/versions/\\d+/")

/**
 * Fails when [jar] holds a class of one of the [excludedPackages].
 *
 * It guards a shadow jar against bundling a library that the server brings itself in a version or
 * fork of its own, such as Brigadier. A relocated copy passes.
 */
abstract class CheckShadowJarExcludes : DefaultTask() {

    /**
     * The shadow jar to read.
     */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jar: RegularFileProperty

    /**
     * The packages, as paths such as `com/mojang/brigadier`, whose classes and those of their
     * subpackages the jar must not hold.
     */
    @get:Input
    abstract val excludedPackages: ListProperty<String>

    @TaskAction
    fun check() {
        val found = excludedClasses(jar.get().asFile, excludedPackages.get())

        if (found.isNotEmpty()) {
            throw GradleException(
                "${jar.get().asFile.name} bundles ${found.size} classes of excluded packages, " +
                        "such as ${found.first()}.",
            )
        }
    }
}

/**
 * Returns the class files of [jar] that belong to one of the [packages] or their subpackages,
 * those of a multi-release jar included.
 */
internal fun excludedClasses(jar: File, packages: List<String>): List<String> {
    return ZipFile(jar).use { zip ->
        zip.entries()
            .asSequence()
            .map { entry -> entry.name }
            .filter { name ->
                val path = name.replace(VERSION_DIRECTORY, "")

                path.endsWith(".class") &&
                        packages.any { excluded -> path.startsWith("$excluded/") }
            }
            .toList()
    }
}
