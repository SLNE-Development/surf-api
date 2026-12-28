package dev.slne.surf.api.command.contract

import dev.slne.surf.api.command.SurfCommand
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.TranslatableComponent
import net.kyori.adventure.text.format.TextColor
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private val AWAIT_TIMEOUT = 10.seconds

/**
 * What the executors, parsers and providers of a case saw, in order. Any thread may record.
 */
internal class Recorder {
    private val recorded = CopyOnWriteArrayList<Any?>()

    val values: List<Any?> get() = recorded

    fun record(value: Any?) {
        recorded.add(value)
    }
}

/**
 * Registers [commands] and completes the enable of the plugin.
 */
internal fun CommandContractHarness.started(vararg commands: SurfCommand<Audience>) {
    for (command in commands) {
        registry.register(command)
    }
    start()
}

/**
 * Advances the harness until [condition] holds.
 */
internal fun CommandContractHarness.await(description: String, condition: () -> Boolean) {
    val deadline = TimeSource.Monotonic.markNow() + AWAIT_TIMEOUT

    while (!condition()) {
        expect(deadline.hasNotPassedNow()) { "Waited $AWAIT_TIMEOUT in vain for $description." }
        advance()
    }
}

internal fun <T> CommandContractHarness.resultOf(request: CompletableFuture<T>): T {
    await("the suggestions") { request.isDone }

    return request.join()
}

/**
 * Returns the lines that [sender] can turn [line] into by accepting a suggestion, sorted.
 */
internal fun CommandContractHarness.completions(
    sender: CommandContractSender,
    line: String,
): List<String> {
    return resultOf(sender.suggest(line))
        .map { suggestion -> suggestion.completion }
        .sorted()
}

/**
 * Runs [line] and expects it to record [expected].
 */
internal fun CommandContractHarness.expectValue(
    sender: CommandContractSender,
    recorder: Recorder,
    line: String,
    expected: Any?,
) {
    val before = recorder.values.size
    sender.run(line)

    await("'$line' to run") { recorder.values.size > before }
    expectEquals(expected, recorder.values[before], "the value of '$line'")
}

/**
 * Runs [line] and expects it to fail with a message and without recording anything.
 *
 * @return the messages that the failure sent
 */
internal fun CommandContractHarness.expectRefused(
    sender: CommandContractSender,
    recorder: Recorder,
    line: String,
): List<Component> {
    val valuesBefore = recorder.values.size
    val messagesBefore = sender.messages.size
    sender.run(line)

    await("a failure of '$line'") { sender.messages.size > messagesBefore }
    expectEquals(valuesBefore, recorder.values.size, "the values recorded after '$line'")

    return sender.messages.drop(messagesBefore)
}

/**
 * Runs [line], which no command takes for [sender], and expects it to record nothing.
 *
 * Unlike [expectRefused], it expects no message, because a platform may forward such a line without
 * one.
 */
internal fun expectUnavailable(sender: CommandContractSender, recorder: Recorder, line: String) {
    val valuesBefore = recorder.values.size

    expectEquals(null, sender.run(line), "the result of '$line'")
    expectEquals(valuesBefore, recorder.values.size, "the values recorded after '$line'")
}

internal fun expect(condition: Boolean, message: () -> String) {
    if (!condition) {
        throw AssertionError(message())
    }
}

internal fun <T> expectEquals(expected: T, actual: T, what: String) {
    expect(expected == actual) { "Expected $expected for $what, but got $actual." }
}

internal inline fun <reified T : Throwable> expectFailure(what: String, action: () -> Unit): T {
    val failure = runCatching(action).exceptionOrNull()

    if (failure !is T) {
        throw AssertionError("Expected a ${T::class.simpleName} from $what, but got $failure.")
    }

    return failure
}

/**
 * Expects one of [components] to hold [text] in [color].
 */
internal fun expectFormatted(components: List<Component>, text: String, color: TextColor) {
    val isShown = components
        .asSequence()
        .flatMap { component -> component.parts() }
        .any { part -> part is TextComponent && part.content() == text && part.color() == color }

    expect(isShown) { "Expected '$text' in $color, but got $components." }
}

/**
 * Expects one of [components] to hold the translation [key] and, if not `null`, the [argument].
 */
internal fun expectTranslated(components: List<Component>, key: String, argument: String? = null) {
    val parts = components.flatMap { component -> component.parts().toList() }

    expect(parts.any { part -> part is TranslatableComponent && part.key() == key }) {
        "Expected the translation $key, but got $components."
    }
    if (argument != null) {
        expect(parts.any { part -> part is TextComponent && part.content() == argument }) {
            "Expected the argument '$argument', but got $components."
        }
    }
}

/**
 * Returns this component, its children and the arguments of its translations, all the way down.
 */
private fun Component.parts(): Sequence<Component> {
    val component = this

    return sequence {
        yield(component)
        if (component is TranslatableComponent) {
            for (argument in component.arguments()) {
                yieldAll(argument.asComponent().parts())
            }
        }
        for (child in component.children()) {
            yieldAll(child.parts())
        }
    }
}
