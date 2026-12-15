package dev.slne.surf.api.config.manager

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.config.ConfigFormat
import dev.slne.surf.api.config.LoadConfigException
import dev.slne.surf.api.config.SaveConfigException
import dev.slne.surf.api.config.SerializationConfigException
import dev.slne.surf.api.config.migration.ConfigMigrations
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import org.spongepowered.configurate.ConfigurateException
import org.spongepowered.configurate.ConfigurationNode
import org.spongepowered.configurate.loader.ConfigurationLoader
import org.spongepowered.configurate.serialize.SerializationException
import org.spongepowered.configurate.serialize.TypeSerializerCollection
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.notExists
import kotlin.io.path.readText

/**
 * Reads, migrates and writes one configuration file with Configurate.
 *
 * Not thread-safe; [dev.slne.surf.api.config.ConfigHandle] serializes the access. [config] is
 * volatile, so readers on other threads see the value the last load, [reload], [edit] or [update]
 * installed.
 *
 * [save], [edit] and [update] first serialize the value into a scratch copy of the node and read it
 * back, which runs the constraints and post-processors of [C]. A value that fails that check, or a
 * file that cannot be written, leaves [config], the node and the file unchanged.
 *
 * @param C the configuration class
 */
@InternalSurfApi
class SpongeConfigManager<C : Any> private constructor(
    private val configClass: Class<C>,
    private val path: Path,
    private val loader: ConfigurationLoader<out ConfigurationNode>,
    private val migrations: ConfigMigrations<C>,
    private var node: ConfigurationNode,
    config: C,
) {

    /**
     * The current configuration.
     */
    @Volatile
    var config: C = config
        private set

    /**
     * Writes [config] to the file, keeping keys the class does not know.
     *
     * @throws SerializationConfigException if [config] violates a constraint or is refused by a
     * post-processor
     * @throws SaveConfigException if the file cannot be written
     */
    fun save() {
        commit(config)
    }

    /**
     * Applies [block] to a copy of [config] and writes the copy; [config] is replaced by the copy
     * only once the file is written.
     *
     * The copy is made by serializing [config] and reading it back, so state the file does not
     * store is reset in it, and the call fails before [block] runs if [config] cannot be read back.
     *
     * @param block changes the copy it receives; an exception it throws leaves [config] and the
     * file unchanged and propagates
     * @throws SerializationConfigException if the copy violates a constraint or is refused by a
     * post-processor
     * @throws SaveConfigException if the file cannot be written
     */
    fun edit(block: C.() -> Unit) {
        val copy = checked(node.copy(), config)
        copy.block()
        commit(copy)
    }

    /**
     * Writes the result of [transform] and installs it as [config] once the file is written.
     *
     * @param transform returns the new value for the current one
     * @return the installed configuration
     * @throws SerializationConfigException if the result violates a constraint or is refused by a
     * post-processor
     * @throws SaveConfigException if the file cannot be written
     */
    fun update(transform: (C) -> C): C {
        val updated = transform(config)
        commit(updated)

        return updated
    }

    /**
     * Reads the file into a candidate, migrates it in memory and installs it once [validate]
     * accepts it.
     *
     * The file is written only when a migration ran and the candidate was installed. A file that
     * holds no configuration, such as an emptied or deleted one, keeps [config] and logs a warning.
     *
     * @param validate checks the candidate; an exception it throws leaves [config] and the file
     * unchanged and propagates
     * @return the installed configuration
     * @throws LoadConfigException if the file cannot be read or migrated
     * @throws SerializationConfigException if the file does not match [C]
     * @throws SaveConfigException if the migrated file cannot be written
     */
    fun reload(validate: (C) -> Unit): C {
        val candidateNode = readCandidateNode() ?: return config
        val isMigrated = loading(configClass) { migrations.migrate(candidateNode) }
        val candidate = loading(configClass) { candidateNode.get(configClass) } ?: return config

        validate(candidate)

        if (isMigrated) {
            checked(candidateNode, candidate)
            write(candidateNode)
        }

        node = candidateNode
        config = candidate

        return candidate
    }

    /**
     * Writes [value] through a scratch copy of the node, then installs it.
     */
    private fun commit(value: C) {
        val candidateNode = node.copy()
        checked(candidateNode, value)
        write(candidateNode)

        node = candidateNode
        config = value
    }

    /**
     * Serializes [value] into [target] and reads it back, which runs the constraints and
     * post-processors.
     *
     * @return the value as read back, a copy of [value]
     */
    private fun checked(target: ConfigurationNode, value: C): C {
        try {
            target.set(configClass, value)

            return target.get(configClass) ?: throw SerializationConfigException(
                "Config ${configClass.name} is empty after serialization",
            )
        } catch (exception: SerializationException) {
            throw SerializationConfigException(
                "Config ${configClass.name} was rejected: ${exception.message}",
                exception,
            )
        }
    }

    private fun write(target: ConfigurationNode) {
        try {
            loader.save(target)
        } catch (exception: ConfigurateException) {
            log.atSevere()
                .withCause(exception)
                .log("Failed to save config %s", configClass.name)
            throw SaveConfigException(
                "Failed to save config ${configClass.name}: ${exception.message}",
                exception,
            )
        }
    }

    /**
     * Reads the file into a new node; `null` when the file holds no configuration.
     */
    private fun readCandidateNode(): ConfigurationNode? {
        val candidateNode = loading(configClass) { if (isBlankFile()) null else loader.load() }

        if (candidateNode == null || candidateNode.empty()) {
            log.atWarning()
                .log(
                    "Config file of %s is empty or missing; keeping the current value",
                    configClass.name,
                )

            return null
        }

        return candidateNode
    }

    /**
     * Whether the file is missing or holds only whitespace, which not every format's loader
     * accepts.
     */
    private fun isBlankFile(): Boolean = path.notExists() || path.readText().isBlank()

    @InternalSurfApi
    companion object {
        private val log = logger()

        /**
         * Reads the file at [path], applying [migrations] and writing it back with the defaults
         * of [configClass].
         *
         * @param configClass the configuration class
         * @param path the file; it and its folder are created if missing
         * @param format the format of the file
         * @param migrations the migrations to apply
         * @param serializers the serializers of the file, for its whole lifetime
         * @return the manager holding the loaded configuration
         * @throws SerializationConfigException if the file does not match [configClass]
         * @throws LoadConfigException if the file cannot be read, migrated or written
         */
        fun <C : Any> open(
            configClass: Class<C>,
            path: Path,
            format: ConfigFormat,
            migrations: ConfigMigrations<C>,
            serializers: TypeSerializerCollection,
        ): SpongeConfigManager<C> {
            val loader = format.loaderBuilder()
                .path(path)
                .defaultOptions { options ->
                    options.serializers(serializers)
                        .shouldCopyDefaults(true)
                }
                .build()

            return loading(configClass) {
                path.toAbsolutePath().parent?.createDirectories()
                val node = loader.load()
                migrations.migrate(node)
                val config = node.get(configClass)
                    ?: throw LoadConfigException("Config ${configClass.name} is empty after load")

                node.set(configClass, config)
                loader.save(node)

                SpongeConfigManager(configClass, path, loader, migrations, node, config)
            }
        }

        /**
         * Runs [action], which reads or migrates the file of [configClass], and reports its
         * failures as [dev.slne.surf.api.config.ConfigException]s.
         */
        private inline fun <T> loading(configClass: Class<*>, action: () -> T): T {
            try {
                return action()
            } catch (exception: SerializationException) {
                log.atSevere()
                    .withCause(exception)
                    .log("Failed to deserialize config %s", configClass.name)
                throw SerializationConfigException(
                    "Failed to deserialize config ${configClass.name}: ${exception.message}",
                    exception,
                )
            } catch (exception: ConfigurateException) {
                log.atSevere()
                    .withCause(exception)
                    .log("Failed to load config %s", configClass.name)
                throw LoadConfigException(
                    "Failed to load config ${configClass.name}: ${exception.message}",
                    exception,
                )
            } catch (exception: IOException) {
                log.atSevere()
                    .withCause(exception)
                    .log("Failed to read config %s", configClass.name)
                throw LoadConfigException(
                    "Failed to read config ${configClass.name}: ${exception.message}",
                    exception,
                )
            }
        }
    }
}
