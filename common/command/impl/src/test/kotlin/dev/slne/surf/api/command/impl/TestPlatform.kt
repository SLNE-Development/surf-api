package dev.slne.surf.api.command.impl

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.tree.CommandNode
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.internal.CommandExecutorDefinition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import net.kyori.adventure.audience.Audience

internal class TestSender(vararg permissions: String) : Audience {
    val permissions = setOf(*permissions)
}

internal class TestSource(val sender: TestSender)

internal fun sourceWith(vararg permissions: String): TestSource {
    return TestSource(TestSender(*permissions))
}

internal object TestPlatform : CommandPlatform<TestSource, TestSender> {
    override fun senderOf(source: TestSource): TestSender = source.sender

    override fun hasPermission(sender: TestSender, permission: String): Boolean {
        return permission in sender.permissions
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
