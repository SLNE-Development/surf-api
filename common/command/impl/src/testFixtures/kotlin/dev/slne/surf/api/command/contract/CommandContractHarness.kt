package dev.slne.surf.api.command.contract

import dev.slne.surf.api.command.SurfCommandRegistry
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import java.util.*
import java.util.concurrent.CompletableFuture

/**
 * A platform with one plugin, as the [CommandContract] drives it. Each case gets a new one and
 * closes it.
 *
 * A case registers its commands with the [registry], calls [start] and lets its senders use them
 * afterwards. It may create a sender with [newSender] before it calls [start]. It calls the harness
 * and its senders from one thread; only its commands call members of a sender from the thread that
 * runs them. The harness of a server that ticks on its own runs the case off the tick threads. What
 * a harness does not offer it names in [missingFeatures]; the members of such a feature are never
 * called.
 */
interface CommandContractHarness : AutoCloseable {

    /**
     * The reason why the platform lacks a feature, for each feature that it lacks.
     */
    val missingFeatures: Map<CommandContractFeature, String> get() = emptyMap()

    /**
     * The command registry of the plugin.
     */
    val registry: SurfCommandRegistry<Audience>

    /**
     * Completes the enable of the plugin, after which senders can use the registered commands.
     */
    fun start()

    /**
     * Returns a new sender that holds exactly [permissions].
     */
    fun newSender(vararg permissions: String): CommandContractSender

    /**
     * Lets the platform make progress, for example by one server tick. A platform that runs on its
     * own waits a few milliseconds.
     */
    fun advance()

    /**
     * Returns what the help of the platform says about the command [label], or `null` without an
     * entry. Part of [CommandContractFeature.HELP].
     */
    fun helpOf(label: String): CommandContractHelp? {
        notOffered(CommandContractFeature.HELP)
    }

    /**
     * A player whom the server knows, online or cached, and whom every sender may see. Part of
     * [CommandContractFeature.OFFLINE_PLAYERS].
     */
    val knownPlayer: CommandContractPlayer
        get() = notOffered(CommandContractFeature.OFFLINE_PLAYERS)

    /**
     * Cancels what still runs. The commands of the case are not used afterwards.
     */
    override fun close()
}

/**
 * A sender of a [CommandContractHarness], with what it is shown and receives.
 */
interface CommandContractSender {

    /**
     * The object that the commands see as their sender.
     */
    val audience: Audience

    /**
     * Every message the sender has received, in order, as the platform got it: a translatable
     * component is not translated.
     */
    val messages: List<Component>

    /**
     * Runs [line], written without a slash, as if the sender typed it, on the thread that owns the
     * sender if the platform has one.
     *
     * A line that no command takes for the sender may leave no message, for example where a proxy
     * forwards it to its backend server.
     *
     * @return the result of the line as `/execute store result` reads it, or `null` if no command
     *   takes the line, also where the platform forwards it, or if it failed while Brigadier ran
     *   it; without [CommandContractFeature.RESULTS], 1 for a line that ran
     */
    fun run(line: String): Int?

    /**
     * Asks for the suggestions at the end of [line], as a client does on a key press. Part of
     * [CommandContractFeature.SUGGESTIONS].
     */
    fun suggest(line: String): CompletableFuture<List<CommandContractSuggestion>> {
        notOffered(CommandContractFeature.SUGGESTIONS)
    }

    /**
     * Returns the lines that the client of the sender is shown from the command [label] on, each as
     * the labels and the `<name>` of each argument, joined by spaces. Empty if the client is not
     * shown the command. Part of [CommandContractFeature.CLIENT_TREE].
     */
    fun clientTree(label: String): List<String> {
        notOffered(CommandContractFeature.CLIENT_TREE)
    }

    /**
     * Sends the client its commands again, as a plugin does after a requirement changed. Part of
     * [CommandContractFeature.CLIENT_TREE].
     */
    fun refreshClientTree() {
        notOffered(CommandContractFeature.CLIENT_TREE)
    }

    /**
     * Lets the sender leave. Part of [CommandContractFeature.DISCONNECT].
     */
    fun disconnect() {
        notOffered(CommandContractFeature.DISCONNECT)
    }

    /**
     * Returns whether the calling thread owns the sender. An executor calls it. Part of
     * [CommandContractFeature.OWNING_THREADS].
     */
    fun isOwnedByCurrentThread(): Boolean {
        notOffered(CommandContractFeature.OWNING_THREADS)
    }

    /**
     * Runs [line] like [run], but from a thread that does not own the sender. Part of
     * [CommandContractFeature.OWNING_THREADS].
     */
    fun runFromAnotherThread(line: String) {
        notOffered(CommandContractFeature.OWNING_THREADS)
    }
}

/**
 * One suggestion as a sender receives it.
 *
 * @property completion the whole line once the sender accepts the suggestion
 * @property tooltip the tooltip as the platform got it, or `null` without one
 */
data class CommandContractSuggestion(val completion: String, val tooltip: Component?)

/**
 * A player whom the server of a harness knows.
 */
data class CommandContractPlayer(val name: String, val uuid: UUID)

/**
 * The entry of one command in the help of a platform.
 *
 * @property description the description of the command, or `null` without one
 * @property usage the lines that can follow the label, as the help writes them
 */
data class CommandContractHelp(val description: String?, val usage: String)

private fun notOffered(feature: CommandContractFeature): Nothing {
    throw UnsupportedOperationException("The harness does not offer $feature.")
}
