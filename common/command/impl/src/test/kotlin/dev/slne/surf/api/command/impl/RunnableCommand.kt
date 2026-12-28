package dev.slne.surf.api.command.impl

import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.suggestion.Suggestion
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.impl.execution.CommandExecution
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.suggestion.SuggestionRequests
import kotlinx.coroutines.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TranslatableComponent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds

private val RUN_TIMEOUT = 30.seconds

/**
 * A command that runs through [CommandExecution], with an owner and a scope of its own.
 */
internal class RunnableCommand(command: SurfCommand<TestSender>) {
    private val job = SupervisorJob()
    val scope = CoroutineScope(job + Dispatchers.Default)
    val requests = SuggestionRequests()
    private val compiler = CommandCompiler(
        platform = TestPlatform,
        invoker = CommandExecution(TestPlatform),
        owner = CommandOwner("Test", scope),
        requests = requests,
    )
    val dispatcher = dispatcherOf(compiler.compile(command))

    fun execute(line: String, source: TestSource = sourceWith()): Int {
        return dispatcher.execute(line, source)
    }

    fun suggest(line: String, source: TestSource = sourceWith()): CompletableFuture<Suggestions> {
        return dispatcher.getCompletionSuggestions(dispatcher.parse(line, source))
    }

    /**
     * Asks the only node that can follow [line] for its suggestions itself, so that a test holds
     * the future of that node and not the one that Brigadier merges.
     */
    fun suggestAtNode(line: String): CompletableFuture<Suggestions> {
        val context = dispatcher.parse(line, sourceWith()).context
        val position = context.findSuggestionContext(line.length)
        val node = position.parent.children.single()
        val builder = SuggestionsBuilder(line, position.startPos)

        return node.listSuggestions(context.build(line), builder)
    }

    fun suggestions(line: String, source: TestSource = sourceWith()): List<String> {
        return textsOf(suggest(line, source))
    }

    /**
     * Waits until every run that is still going on has ended.
     */
    fun awaitRuns() {
        runBlocking {
            withTimeout(RUN_TIMEOUT) {
                for (run in job.children.toList()) {
                    run.join()
                }
            }
        }
    }
}

/**
 * A thread that runs what it was given only when a test calls [runQueued].
 */
internal class QueuedDispatcher : CoroutineDispatcher() {
    private val blocks = ConcurrentLinkedQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        blocks.add(block)
    }

    fun runQueued() {
        while (true) {
            val block = blocks.poll() ?: return
            block.run()
        }
    }
}

/**
 * Runs each block on a new thread and returns once the thread has finished.
 */
internal object JoinedThreadDispatcher : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) {
        thread { block.run() }.join()
    }
}

/**
 * Waits for [request] and returns the texts it suggests.
 */
internal fun textsOf(request: CompletableFuture<Suggestions>): List<String> {
    return suggestionsOf(request).map { suggestion -> suggestion.text }
}

internal fun suggestionsOf(request: CompletableFuture<Suggestions>): List<Suggestion> {
    return request.get(RUN_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS).list
}

internal fun sourceOn(thread: CoroutineDispatcher): TestSource {
    return TestSource(TestSender(), isOwned = false, thread = thread)
}

/**
 * The component of a failure that [TestPlatform] converted into its own message.
 */
internal fun componentOf(failure: CommandSyntaxException): Component {
    return assertIs<PlatformMessage>(failure.rawMessage).component
}

internal fun translationKeyOf(failure: CommandSyntaxException): String {
    return componentOf(failure)
        .children()
        .filterIsInstance<TranslatableComponent>()
        .single()
        .key()
}
