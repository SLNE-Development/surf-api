package dev.slne.surf.api.minestom.server.luckperms

import dev.slne.surf.api.minestom.permission.MinestomPermissions
import dev.slne.surf.api.minestom.permission.PermissionProvider
import dev.slne.surf.api.minestom.server.SurfMinestomFeature
import dev.slne.surf.api.minestom.server.SurfMinestomServer
import dev.slne.surf.api.minestom.server.SurfMinestomServerBuilder
import dev.slne.surf.api.minestom.server.SurfMinestomServerDsl
import dev.slne.surf.api.minestom.server.impl.PluginsDirectory
import dev.slne.surf.api.minestom.server.luckperms.config.LuckPermsConfigAdapter
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfContexts
import me.lucko.luckperms.minestom.CommandRegistry
import me.lucko.luckperms.minestom.LuckPermsMinestom
import net.kyori.adventure.util.TriState
import net.luckperms.api.LuckPerms
import net.luckperms.api.model.user.User
import net.luckperms.api.util.Tristate
import org.springframework.context.ApplicationContext
import java.nio.file.Path
import java.util.*
import kotlin.io.path.div

/**
 * Configures [withLuckPerms].
 */
@SurfMinestomServerDsl
class LuckPermsFeatureBuilder internal constructor() {

    /**
     * Where LuckPerms keeps its configuration and data. Defaults to `luckperms` inside the plugins
     * directory, which the `surf.minestom.plugins` system property moves.
     */
    var dataDirectory: Path = PluginsDirectory.dataFolder("luckperms")

    /**
     * Whether the `/lp` commands are registered.
     */
    var registerCommands: Boolean = true

    internal val customizers = mutableListOf<LuckPermsMinestom.Builder.() -> Unit>()

    /**
     * Customizes the LuckPerms builder, e.g. to add context providers or permission suggestions.
     */
    fun customize(block: LuckPermsMinestom.Builder.() -> Unit) {
        customizers += block
    }
}

/**
 * Runs LuckPerms on this server and resolves every permission check of the surf api with it.
 *
 * Loading the feature registers the running api as the `LuckPerms` bean [LUCK_PERMS_BEAN] of
 * surf-api's root context, so plugins inject it or [dev.slne.surf.api.luckperms.SurfLuckPerms].
 * Disabling it removes the bean and the permission provider it installed.
 *
 * LuckPerms downloads its libraries at runtime and adds them to the system class path through the
 * instrumentation API. The server jar therefore has to declare the LuckPerms agent in the
 * manifest:
 *
 * ```
 * Launcher-Agent-Class: me.lucko.luckperms.minestom.dependencies.LuckPermsAgent
 * ```
 *
 * When the server jar already has a `Launcher-Agent-Class` of its own, call
 * `LuckPermsAgent.agentmain(args, instrumentation)` from that agent instead. Servers built with
 * the `dev.slne.surf.api.gradle.minestom-server` Gradle plugin need neither: the plugin lists the
 * LuckPerms agent in `Surf-Delegate-Agent-Classes`, and the bootstrap agent calls it.
 */
@InternalSurfApi
class LuckPermsFeature internal constructor(
    private val settings: LuckPermsFeatureBuilder,
) : SurfMinestomFeature {

    override val id: String = ID

    private var instance: LuckPerms? = null

    private val permissionProvider = PermissionProvider { player, permission ->
        permissionValue(player.uuid, permission)
    }

    /**
     * The LuckPerms api; throws [IllegalStateException] before [load] and after [disable].
     */
    val luckPerms: LuckPerms
        get() = checkNotNull(instance) { "LuckPerms has not been loaded yet" }

    override fun load(api: SurfMinestomServer) {
        val dataDirectory = settings.dataDirectory
        val builder = LuckPermsMinestom.builder(dataDirectory)
            .configurationAdapter { plugin ->
                LuckPermsConfigAdapter(plugin, dataDirectory / "config.yml")
            }

        if (settings.registerCommands) {
            builder.commandRegistry(CommandRegistry.minestom())
        }

        for (customizer in settings.customizers) {
            builder.customizer()
        }

        val luckPerms = builder.enable()

        try {
            LuckPermsRootBean.register(SurfContexts.root, luckPerms)
        } catch (failure: Throwable) {
            val cleanupFailure = runCatching { LuckPermsMinestom.disable() }.exceptionOrNull()

            if (cleanupFailure != null) {
                failure.addSuppressed(cleanupFailure)
            }

            throw failure
        }

        instance = luckPerms
        MinestomPermissions.installProvider(permissionProvider)
    }

    override fun disable(api: SurfMinestomServer) {
        if (instance == null) return

        instance = null

        try {
            releaseLuckPerms(permissionProvider, SurfContexts.rootOrNull)
        } finally {
            LuckPermsMinestom.disable()
        }
    }

    /**
     * The value of [permission] for the loaded user [uuid]; unset while the user is not loaded.
     */
    fun permissionValue(uuid: UUID, permission: String): TriState {
        val user = loadedUser(uuid) ?: return TriState.NOT_SET

        return when (user.cachedData.permissionData.checkPermission(permission)) {
            Tristate.TRUE -> TriState.TRUE
            Tristate.FALSE -> TriState.FALSE
            Tristate.UNDEFINED -> TriState.NOT_SET
        }
    }

    /**
     * The user [uuid], if LuckPerms has them loaded.
     */
    fun loadedUser(uuid: UUID): User? = instance?.userManager?.getUser(uuid)

    @InternalSurfApi
    companion object {
        const val ID = "luckperms"

        /**
         * The name of the `LuckPerms` bean the feature registers in surf-api's root context.
         */
        const val LUCK_PERMS_BEAN = LuckPermsRootBean.NAME

        /**
         * The installed LuckPerms feature.
         */
        val instance: LuckPermsFeature
            get() = SurfMinestomServer.instance.feature(ID) as? LuckPermsFeature
                ?: error(
                    "LuckPerms is not installed, call withLuckPerms() in surfMinestomServer { }",
                )
    }
}

/**
 * Uninstalls [permissionProvider] and removes the LuckPerms bean from [root].
 *
 * A permission provider that the server installed after the feature's own stays in place.
 *
 * @param root surf-api's root context, or `null` when none is installed
 */
internal fun releaseLuckPerms(permissionProvider: PermissionProvider, root: ApplicationContext?) {
    if (MinestomPermissions.provider === permissionProvider) {
        MinestomPermissions.installProvider(null)
    }

    if (root != null) {
        LuckPermsRootBean.remove(root)
    }
}

/**
 * Runs LuckPerms on this server and resolves every permission check of the surf api with it.
 *
 * @see LuckPermsFeature
 */
fun SurfMinestomServerBuilder.withLuckPerms(block: LuckPermsFeatureBuilder.() -> Unit = {}) {
    install(LuckPermsFeature(LuckPermsFeatureBuilder().apply(block)))
}
