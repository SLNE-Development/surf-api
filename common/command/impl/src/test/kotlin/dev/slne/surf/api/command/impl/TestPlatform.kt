package dev.slne.surf.api.command.impl

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.Message
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.tree.CommandNode
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.suggestion.SuggestionRequests
import dev.slne.surf.api.command.internal.CommandExecutorDefinition
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import java.util.concurrent.ConcurrentLinkedQueue

internal class TestSender(vararg permissions: String) : Audience {
    val permissions = setOf(*permissions)

    /**
     * What the sender got, reported failures included, in order.
     */
    val messages = ConcurrentLinkedQueue<Component>()

    override fun sendMessage(message: Component) {
        messages.add(message)
    }
}

/**
 * @property isOwned whether every thread counts as the one that owns this source
 * @property thread where a run of this source starts and resumes, `null` for the scope's dispatcher
 */
internal class TestSource(
    val sender: TestSender,
    val isOwned: Boolean = true,
    val thread: CoroutineDispatcher? = null,
) {
    val reports = ConcurrentLinkedQueue<CommandSyntaxException>()
}

/**
 * The message of [TestPlatform], to tell a converted failure from the one a command threw.
 */
internal class PlatformMessage(val component: Component) : Message {
    override fun getString(): String = component.toString()
}

internal fun sourceWith(vararg permissions: String): TestSource {
    return TestSource(TestSender(*permissions))
}

internal object TestPlatform : CommandPlatform<TestSource, TestSender> {
    override fun senderOf(source: TestSource): TestSender = source.sender

    override fun hasPermission(sender: TestSender, permission: String): Boolean {
        return permission in sender.permissions
    }

    override fun requestKey(source: TestSource): Any = source.sender

    override fun isOwned(source: TestSource): Boolean = source.isOwned

    override fun dispatcherOf(source: TestSource, scope: CoroutineScope): CoroutineDispatcher? {
        return source.thread
    }

    override fun toMessage(component: Component): Message = PlatformMessage(component)

    override fun report(source: TestSource, failure: CommandSyntaxException) {
        source.reports.add(failure)
        source.sender.messages.add(messageOf(failure))
    }

    private fun messageOf(failure: CommandSyntaxException): Component {
        val message = failure.rawMessage

        return if (message is PlatformMessage) message.component else Component.text(message.string)
    }
}

internal class RecordingInvoker : CommandInvoker<TestSource, TestSender> {
    val executors = ArrayList<CommandExecutorDefinition<TestSender>>()

    override fun invoke(
        context: CommandContext<TestSource>,
        owner: CommandOwner,
        executor: CommandExecutorDefinition<TestSender>,
    ): Int {
        executors += executor
        return 1
    }
}

/**
 * A command with an owner of its own, compiled into a dispatcher.
 */
internal class CompiledCommand(command: SurfCommand<TestSender>) {
    val invoker = RecordingInvoker()
    val compiler = CommandCompiler(
        platform = TestPlatform,
        invoker = invoker,
        owner = CommandOwner("Test", CoroutineScope(Job())),
        requests = SuggestionRequests(),
    )
    val nodes: List<LiteralCommandNode<TestSource>> = compiler.compile(command)
    val dispatcher = dispatcherOf(nodes)

    fun execute(line: String, source: TestSource = sourceWith()): Int {
        return dispatcher.execute(line, source)
    }

    fun suggestions(line: String, source: TestSource = sourceWith()): List<String> {
        return dispatcher.suggestions(line, source)
    }
}

internal fun dispatcherOf(nodes: List<CommandNode<TestSource>>): CommandDispatcher<TestSource> {
    val dispatcher = CommandDispatcher<TestSource>()
    for (node in nodes) {
        dispatcher.root.addChild(node)
    }

    return dispatcher
}

internal fun CommandDispatcher<TestSource>.suggestions(
    line: String,
    source: TestSource,
): List<String> {
    return getCompletionSuggestions(parse(line, source))
        .join()
        .list
        .map { suggestion -> suggestion.text }
}

/**
 * The tree below and including this node, one line per node; `*` marks an executable one.
 */
internal fun CommandNode<TestSource>.outline(indent: String = ""): List<String> {
    val line = if (command == null) "$indent$usageText" else "$indent$usageText *"

    return listOf(line) + children.flatMap { child -> child.outline("$indent  ") }
}
