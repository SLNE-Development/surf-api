package dev.slne.surf.api.velocity.server.command

import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.tree.RootCommandNode
import com.velocitypowered.api.command.CommandSource
import com.velocitypowered.api.plugin.PluginContainer
import com.velocitypowered.api.plugin.PluginManager
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.proxy.command.VelocityCommandManager
import dev.slne.surf.api.command.SurfCommand
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.kyori.adventure.identity.Identity
import net.kyori.adventure.text.Component
import java.util.*
import java.util.concurrent.*

internal const val PLUGIN_THREAD = "plugin-executor"

/**
 * The real command manager of the proxy with a registrar for one plugin, whose executor has a
 * thread named [PLUGIN_THREAD].
 */
internal class CommandManagerHarness : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob())
    private val pluginExecutor = executor(PLUGIN_THREAD)
    private val proxyExecutor = executor("proxy-executor")
    private val plugin = Any()
    private val labels = velocityCommandLabels()

    private val pluginManager = mockk<PluginManager> {
        every { ensurePluginContainer(any()) } answers {
            container(if (firstArg<Any>() === plugin) pluginExecutor else proxyExecutor)
        }
    }

    val commandManager = VelocityCommandManager(mockk(relaxed = true), pluginManager)

    val server = mockk<ProxyServer> {
        every { commandManager } returns this@CommandManagerHarness.commandManager
    }

    val registrar = VelocityCommandRegistrar(server)

    val messages = LinkedBlockingQueue<Component>()
    val permissions: MutableSet<String> = ConcurrentHashMap.newKeySet()

    val source = mockk<CommandSource> {
        every { get(Identity.UUID) } returns Optional.empty()
        every { hasPermission(any()) } answers { firstArg() in permissions }
        every { sendMessage(any<Component>()) } answers { messages.add(firstArg()) }
    }

    /**
     * A sender whose client translates what it receives.
     */
    val player = mockk<Player> {
        every { uniqueId } returns UUID.randomUUID()
        every { hasPermission(any()) } answers { firstArg() in permissions }
        every { sendMessage(any<Component>()) } answers { messages.add(firstArg()) }
    }

    fun publish(vararg commands: SurfCommand<CommandSource>) {
        val registry = velocityCommandRegistry("Shop", scope, labels)
        for (command in commands) {
            registry.register(command)
        }

        registrar.publish(plugin, registry)
    }

    /**
     * Runs [line] as the proxy does and returns whether the proxy handled it itself.
     */
    fun run(line: String, sender: CommandSource = source): Boolean {
        return commandManager.executeImmediatelyAsync(sender, line)
            .get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    fun request(line: String, sender: CommandSource = source): CompletableFuture<Suggestions> {
        return commandManager.offerBrigadierSuggestions(sender, line)
    }

    fun suggestions(line: String): List<String> {
        return request(line)
            .get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .list
            .map { suggestion -> suggestion.text }
    }

    /**
     * Returns the names of the nodes below [label] in the command list that [sender] receives.
     */
    fun clientNodes(label: String, sender: CommandSource = source): Set<String> {
        val root = RootCommandNode<CommandSource>()
        commandManager.injector.inject(root, sender)

        return root.getChild(label).children.mapTo(HashSet()) { node -> node.name }
    }

    fun nextMessage(): Component? {
        return messages.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    override fun close() {
        scope.cancel()
        pluginExecutor.shutdownNow()
        proxyExecutor.shutdownNow()
    }

    private fun executor(threadName: String): ExecutorService {
        return Executors.newSingleThreadExecutor { task -> Thread(task, threadName) }
    }

    private fun container(executor: ExecutorService): PluginContainer {
        return mockk { every { executorService } returns executor }
    }

    private companion object {
        const val TIMEOUT_SECONDS = 10L
    }
}
