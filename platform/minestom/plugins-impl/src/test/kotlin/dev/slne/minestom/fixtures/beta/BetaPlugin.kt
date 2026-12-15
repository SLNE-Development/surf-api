package dev.slne.minestom.fixtures.beta

import dev.slne.minestom.fixtures.FixtureEvent
import dev.slne.minestom.fixtures.FixtureLog
import dev.slne.minestom.fixtures.FixtureNodeEvent
import dev.slne.minestom.fixtures.alpha.AlphaGreeting
import dev.slne.minestom.fixtures.alpha.AlphaInternals
import dev.slne.surf.api.command.CommandRegistrar
import dev.slne.surf.api.event.SurfEventHandler
import dev.slne.surf.api.minestom.chat.AsyncPlayerChatEvent
import dev.slne.surf.api.minestom.command.CommandAPICommand
import dev.slne.surf.api.minestom.command.dsl.anyExecutor
import dev.slne.surf.api.minestom.event.EventRegistrar
import dev.slne.surf.api.minestom.extension.addListener
import dev.slne.surf.api.minestom.plugin.SurfMinestomPlugin
import dev.slne.surf.api.spring.ManualListenerRegistration
import dev.slne.surf.api.spring.SurfLifecycle
import net.minestom.server.event.Event
import net.minestom.server.event.EventNode
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service

/**
 * The consumer of the two-plugin fixture; it depends on `alpha`.
 */
class BetaPlugin : SurfMinestomPlugin() {
    companion object {
        var greetingFromAlpha: String? = null
        var alphaInternalsVisible: Boolean? = null
        var surfEventsHandled = 0
        var chatEventsHandled = 0
        var registrarNodeEventsHandled = 0
        var manualRegistrarCalls = 0
        var manualNodeEventsHandled = 0
        var injectedLogger: Logger? = null
    }
}

/**
 * The logger `beta` declares itself; it wins over the plugin logger surf-api contributes.
 */
val BETA_OWN_LOGGER: Logger = LoggerFactory.getLogger("beta-own-logger")

/**
 * Records the slf4j [Logger] that `beta`'s context injects by type.
 */
@Component
class BetaLoggerProbe(logger: Logger) {
    init {
        BetaPlugin.injectedLogger = logger
    }
}

@Service
class BetaService(
    private val alpha: AlphaGreeting,
    private val alphaInternals: ObjectProvider<AlphaInternals>,
) : SurfLifecycle, DisposableBean {
    override suspend fun onLoad() {
        FixtureLog += "beta:load"
        BetaPlugin.greetingFromAlpha = alpha.greeting()
        BetaPlugin.alphaInternalsVisible = alphaInternals.ifAvailable != null
    }

    override suspend fun onEnable() {
        FixtureLog += "beta:enable"
    }

    override suspend fun onDisable() {
        FixtureLog += "beta:disable"
    }

    override fun destroy() {
        FixtureLog += "beta:destroy"
    }

    @SurfEventHandler
    fun onFixtureEvent(event: FixtureEvent) {
        BetaPlugin.surfEventsHandled++
    }
}

/**
 * Registers a command in the enable phase, while `beta` is the current plugin.
 */
@Component
class BetaCommands : CommandRegistrar {
    override fun register() {
        CommandAPICommand(BETA_COMMAND).anyExecutor { _, _ -> }.register()
    }
}

const val BETA_COMMAND = "beta-fixture-command"

/**
 * A chat listener on the surf event bus.
 */
@Component
class BetaChatListener {
    @SurfEventHandler
    suspend fun onChat(event: AsyncPlayerChatEvent) {
        BetaPlugin.chatEventsHandled++
    }
}

/**
 * Listens through the child node surf-api hands to it.
 */
@Component
class BetaRegistrar : EventRegistrar {
    override fun register(node: EventNode<Event>) {
        node.addListener<FixtureNodeEvent> { BetaPlugin.registrarNodeEventsHandled++ }
    }
}

/**
 * A registrar that surf-api must leave to its owner.
 */
@Component
@ManualListenerRegistration
class BetaManualRegistrar : EventRegistrar {
    override fun register(node: EventNode<Event>) {
        BetaPlugin.manualRegistrarCalls++
    }
}

@Configuration(proxyBeanMethods = false)
class BetaBeans {
    @Bean
    fun betaNode(): EventNode<Event> = EventNode.all("beta-listeners")

    @Bean
    @ManualListenerRegistration
    fun betaManualNode(): EventNode<Event> {
        val node = EventNode.all("beta-manual")
        node.addListener<FixtureNodeEvent> { BetaPlugin.manualNodeEventsHandled++ }

        return node
    }

    @Bean
    fun betaOwnLogger(): Logger = BETA_OWN_LOGGER
}
