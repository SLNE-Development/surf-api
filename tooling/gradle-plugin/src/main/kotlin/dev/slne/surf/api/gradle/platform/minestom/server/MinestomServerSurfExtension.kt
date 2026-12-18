package dev.slne.surf.api.gradle.platform.minestom.server

import dev.slne.surf.api.gradle.generators.pluginfiles.MinestomPluginFile.Dependency
import dev.slne.surf.api.gradle.platform.core.CoreSurfExtension
import org.gradle.api.Action
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.domainObjectContainer
import org.gradle.kotlin.dsl.property
import org.gradle.kotlin.dsl.setProperty
import javax.inject.Inject

/**
 * An optional part of the surf Minestom server, shipped as a module of its own.
 *
 * @property agentClass the delegate agent the bootstrap calls for the feature on startup, if any
 * @property mixinConfig the mixin configuration the feature's module ships, if any
 */
public enum class MinestomServerFeature(
    public val module: String,
    internal val agentClass: String? = null,
    internal val mixinConfig: String? = null,
) {
    SIGNED_CHAT("surf-api-minestom-signed-chat-impl"),
    LUCKPERMS(
        "surf-api-minestom-luckperms-impl",
        "me.lucko.luckperms.minestom.dependencies.LuckPermsAgent",
    ),
    SPARK("surf-api-minestom-spark-impl"),
    NPC("surf-api-minestom-npc-impl", mixinConfig = "mixins.surf-api-minestom-server-npc.json"),
    PLAYER_VISIBILITY("surf-api-minestom-player-visibility-impl"),
    CONSOLE(
        "surf-api-minestom-console-impl",
        agentClass = "dev.slne.surf.api.minestom.server.console.ConsoleShutdownAgent",
    ),
    PLUGINS("surf-api-minestom-plugins-impl"),
}

/**
 * Which modules of a surf Minestom server are downloaded when it starts instead of being shaded
 * into the server jar.
 *
 * The project's own modules, the bootstrap and the `shaded` dependencies stay in the server jar
 * in every mode.
 */
public enum class MinestomLibraryMode {
    /**
     * Shades every module into the server jar. Nothing is downloaded.
     */
    SHADE_ALL,

    /**
     * Shades the surf modules (`dev.slne.surf*`, such as surf-api and the bundled plugins) and
     * downloads every other library.
     */
    DOWNLOAD_THIRD_PARTY,

    /**
     * Downloads the surf modules and every other library, which keeps the server jar small.
     */
    DOWNLOAD_ALL,
}

/**
 * Configures the build of a surf Minestom server.
 *
 * ```
 * surfMinestomServerApi {
 *     mainClass("dev.slne.surf.lobby.server.MainKt")
 *
 *     withSignedChat()
 *     withLuckPerms()
 *     withConsole()
 *     withPlugins()
 *
 *     pluginDependencies {
 *         register("surf-core-minestom")
 *     }
 * }
 * ```
 *
 * Calling `withXxx()` only puts the feature's module on the class path; the server still installs
 * it in `surfMinestomServer { }`.
 *
 * By default, the server jar only contains the project's own code, the surf modules and the
 * dependencies declared in the `shaded` configuration. Minestom and every other third-party
 * library are downloaded into `libraries/` when the server starts, see [libraryMode]. With
 * [MinestomLibraryMode.DOWNLOAD_ALL], the surf modules are downloaded as well.
 *
 * Dependencies from repositories that need credentials cannot be downloaded at runtime. Declare
 * them in the `shaded` configuration to embed them in the server jar:
 * ```
 * dependencies {
 *     shaded(libs.private.plugin)
 * }
 * ```
 * The whole resolved closure of a shaded dependency is embedded and therefore not downloaded, which
 * may include public modules it depends on. `isTransitive = false` limits a declaration to the
 * module itself.
 */
public open class MinestomServerSurfExtension @Inject constructor(objects: ObjectFactory) :
    CoreSurfExtension(objects) {

    internal val mainClass = objects.property<String>()
    internal val features = objects.setProperty<MinestomServerFeature>()
    internal val mixinConfigs = objects.setProperty<String>()

    /**
     * Which libraries are downloaded with gremlin when the server starts instead of being shaded
     * into the server jar. Defaults to [MinestomLibraryMode.DOWNLOAD_THIRD_PARTY].
     *
     * Libraries are fetched from the project's HTTP(S) Maven repositories, so libraries that only
     * exist in `mavenLocal()` or need credentials have to be declared in the `shaded`
     * configuration.
     */
    public val libraryMode: Property<MinestomLibraryMode> = objects.property<MinestomLibraryMode>()
        .convention(MinestomLibraryMode.DOWNLOAD_THIRD_PARTY)

    /**
     * The plugins from the `plugins` directory the server's own code uses, by ID.
     *
     * The bootstrap of the server jar puts these plugins, and the plugins they depend on, on the
     * system class path instead of giving each a class loader of its own. The server's code can
     * then use their classes; add them as `compileOnly` dependencies to compile against them. The
     * server does not start when a plugin that is not `optional` is missing.
     */
    public val pluginDependencies: NamedDomainObjectContainer<Dependency> = objects
        .domainObjectContainer(Dependency::class)

    public fun pluginDependencies(action: Action<NamedDomainObjectContainer<Dependency>>) {
        action.execute(pluginDependencies)
    }

    /**
     * The class holding the server's `main` function, e.g. `dev.slne.example.server.MainKt`.
     */
    public fun mainClass(value: String) {
        mainClass.set(value)
    }

    /**
     * Applies the mixin configuration [name], a resource of the server's own code such as
     * `mixins.surf-lobby.json`, in addition to the ones of surf.
     *
     * Every mixin configuration needs a mixin package of its own. Mixin is installed by the
     * bootstrap of the server jar, so the server must not bootstrap Mixin itself.
     */
    public fun mixinConfig(name: String) {
        mixinConfigs.add(name)
    }

    public fun feature(feature: MinestomServerFeature) {
        features.add(feature)
    }

    public fun withSignedChat(): Unit = feature(MinestomServerFeature.SIGNED_CHAT)

    /**
     * Also registers the LuckPerms agent as a delegate agent, which LuckPerms needs to load its
     * libraries.
     */
    public fun withLuckPerms(): Unit = feature(MinestomServerFeature.LUCKPERMS)
    public fun withSpark(): Unit = feature(MinestomServerFeature.SPARK)
    public fun withNpc(): Unit = feature(MinestomServerFeature.NPC)
    public fun withPlayerVisibility(): Unit = feature(MinestomServerFeature.PLAYER_VISIBILITY)
    public fun withConsole(): Unit = feature(MinestomServerFeature.CONSOLE)
    public fun withPlugins(): Unit = feature(MinestomServerFeature.PLUGINS)

    /**
     * Puts the module of every feature on the class path.
     */
    public fun withAllFeatures() {
        MinestomServerFeature.entries.forEach(::feature)
    }
}
