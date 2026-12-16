import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.*
import java.io.File
import java.util.*
import java.util.zip.ZipFile

private const val SPRING_FACTORIES = "META-INF/spring.factories"

/**
 * Fails when `META-INF/spring.factories` of [jar] lacks an entry that one of [bundledJars] ships.
 *
 * A shadow jar that bundles several modules keeps only the first copy of `spring.factories` unless
 * the copies reach a properties transformer. The lost entries, such as Spring Boot's failure
 * analyzers, are not reported at build time and only surface at startup, so the check compares the
 * merged file with every bundled copy.
 */
abstract class CheckShadowSpringFactories : DefaultTask() {

    /**
     * The shadow jar to read.
     */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jar: RegularFileProperty

    /**
     * The jars and directories that the shadow jar bundles.
     */
    @get:Classpath
    abstract val bundledJars: ConfigurableFileCollection

    @TaskAction
    fun check() {
        val shadowJar = jar.get().asFile
        val missing = missingSpringFactoryEntries(shadowJar, bundledJars.files)

        if (missing.isNotEmpty()) {
            throw GradleException(
                "${shadowJar.name} lists no entry ${missing.joinToString()} in $SPRING_FACTORIES.",
            )
        }
    }
}

/**
 * Returns the `key=value` entries of `spring.factories` in [bundled] that [jar] does not list,
 * each followed by the name of the bundled file that ships it.
 */
internal fun missingSpringFactoryEntries(jar: File, bundled: Collection<File>): List<String> {
    val merged = springFactoryEntries(jar)

    return bundled.flatMap { source ->
        springFactoryEntries(source)
            .filter { entry -> entry !in merged }
            .map { entry -> "$entry (${source.name})" }
    }
}

private fun springFactoryEntries(source: File): Set<String> {
    val properties = Properties()

    if (source.isDirectory) {
        val file = File(source, SPRING_FACTORIES)

        if (file.isFile) {
            file.inputStream().use(properties::load)
        }
    } else if (source.isFile) {
        ZipFile(source).use { zip ->
            val entry = zip.getEntry(SPRING_FACTORIES) ?: return emptySet()

            zip.getInputStream(entry).use(properties::load)
        }
    }

    return properties.stringPropertyNames().flatMapTo(LinkedHashSet()) { key ->
        properties.getProperty(key)
            .split(',')
            .map(String::trim)
            .filter { value -> value.isNotEmpty() }
            .map { value -> "$key=$value" }
    }
}
