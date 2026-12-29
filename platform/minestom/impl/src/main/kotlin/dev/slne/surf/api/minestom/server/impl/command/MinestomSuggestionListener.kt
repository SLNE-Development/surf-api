package dev.slne.surf.api.minestom.server.impl.command

import com.mojang.brigadier.ParseResults
import com.mojang.brigadier.StringReader
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import dev.slne.surf.api.minestom.command.MinestomCommandSource
import dev.slne.surf.api.minestom.command.exception.componentOrNull
import dev.slne.surf.api.minestom.event.EventRegistrar
import dev.slne.surf.api.minestom.extension.addListener
import dev.slne.surf.api.minestom.server.impl.command.surf.MinestomCommandRegistrar
import net.minestom.server.MinecraftServer
import net.minestom.server.entity.Player
import net.minestom.server.event.Event
import net.minestom.server.event.EventNode
import net.minestom.server.event.player.PlayerDisconnectEvent
import net.minestom.server.event.player.PlayerPacketEvent
import net.minestom.server.network.packet.client.play.ClientTabCompletePacket
import net.minestom.server.network.packet.server.play.TabCompletePacket
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * Answers tab completion for CommandAPI-owned commands and for commands of the DSL from their
 * Brigadier dispatchers.
 *
 * A request is handled only when its first word is an owned label, spelled exactly for the
 * CommandAPI and in any case for the DSL, and its dispatcher is active; every other request is
 * left to Minestom. A handled request is cancelled, and its response is sent when the suggestion
 * future completes, on whichever thread completes it. A failed future is answered with an empty
 * response. A response carries at most 1000 entries.
 *
 * A player has at most one request in flight. A newer request, or the player's disconnect,
 * cancels the pending one; a cancelled request is dropped without a response. The pending one is
 * cancelled before the newer one is computed, which would otherwise complete it with no entries.
 */
internal class MinestomSuggestionListener(
    private val ownership: MinestomCommandOwnership,
    private val commands: MinestomCommandRegistrar? = null,
) : EventRegistrar {

    private val pendingRequests = ConcurrentHashMap<UUID, CompletableFuture<Suggestions>>()

    override fun register(node: EventNode<Event>) {
        node.addListener(::handlePacket)
        node.addListener(::handleDisconnect)
    }

    private fun handleDisconnect(event: PlayerDisconnectEvent) {
        pendingRequests.remove(event.player.uuid)?.cancel(true)
        commands?.requests?.cancelAll(event.player.uuid)
    }

    private fun handlePacket(event: PlayerPacketEvent) {
        val packet = event.packet as? ClientTabCompletePacket ?: return
        val suggest = suggesterOf(packet.text, event.player) ?: return

        event.isCancelled = true

        val command = StringReader(packet.text)

        if (command.canRead() && command.peek() == '/') {
            command.skip()
        }

        val playerUuid = event.player.uuid
        pendingRequests.remove(playerUuid)?.cancel(true)

        val suggestions = try {
            suggest(command)
        } catch (failure: Throwable) {
            CompletableFuture.failedFuture(failure)
        }
        pendingRequests[playerUuid] = suggestions

        suggestions.whenComplete { result, failure ->
            pendingRequests.remove(playerUuid, suggestions)
            if (suggestions.isCancelled) return@whenComplete

            val response = if (failure != null) {
                MinecraftServer.LOGGER.error(
                    "Failed to compute tab completion for '{}'",
                    packet.text,
                    failure,
                )
                TabCompletePacket(packet.transactionId, 0, 0, emptyList())
            } else {
                val limited = limitTo(result)
                TabCompletePacket(
                    packet.transactionId,
                    limited.range.start,
                    limited.range.length,
                    limited.list.map { suggestion ->
                        TabCompletePacket.Match(
                            suggestion.text,
                            suggestion.tooltip?.componentOrNull(),
                        )
                    },
                )
            }

            event.player.sendPacket(response)
        }
    }

    /**
     * Returns what answers a request for [text] of [player], or `null` if Minestom answers it.
     */
    private fun suggesterOf(
        text: String,
        player: Player,
    ): ((StringReader) -> CompletableFuture<Suggestions>)? {
        if (ownership.findInput(text) != null) {
            val dispatcher = MinestomCommandAPIPlatform.activeDispatcher() ?: return null

            return { command -> suggestionsFor(dispatcher.parse(command, player)) }
        }

        val label = text.removePrefix("/").substringBefore(' ')
        if (commands == null || !commands.owns(label)) return null

        return { command ->
            suggestionsFor(commands.parse(command, MinestomCommandSource(player)))
        }
    }

    companion object {
        private const val MAX_COMMAND_SUGGESTIONS = 1000

        /**
         * Collects the suggestions of the children of the node before the cursor that the sender
         * may use.
         *
         * Mirrors `CommandDispatcher.getCompletionSuggestions`, which lists every child without
         * checking its requirement. The returned future completes exceptionally when any child's
         * future does, and cancelling it cancels the children's futures.
         */
        private fun <S> suggestionsFor(parse: ParseResults<S>): CompletableFuture<Suggestions> {
            val context = parse.context
            val cursor = parse.reader.totalLength
            val suggestionContext = context.findSuggestionContext(cursor)
            val start = minOf(suggestionContext.startPos, cursor)

            val fullInput = parse.reader.string
            val truncatedInput = fullInput.substring(0, cursor)
            val truncatedInputLowerCase = truncatedInput.lowercase(Locale.ROOT)
            val source = context.source

            val futures = suggestionContext.parent.children
                .filter { child -> child.canUse(source) }
                .map { child ->
                    try {
                        child.listSuggestions(
                            context.build(truncatedInput),
                            SuggestionsBuilder(truncatedInput, truncatedInputLowerCase, start),
                        )
                    } catch (_: CommandSyntaxException) {
                        Suggestions.empty()
                    }
                }

            val merged = CompletableFuture.allOf(*futures.toTypedArray()).thenApply {
                Suggestions.merge(fullInput, futures.map { future -> future.join() })
            }
            merged.whenComplete { _, _ ->
                if (merged.isCancelled) {
                    for (future in futures) {
                        future.cancel(true)
                    }
                }
            }

            return merged
        }

        private fun limitTo(
            suggestions: Suggestions,
            size: Int = MAX_COMMAND_SUGGESTIONS,
        ): Suggestions {
            return if (suggestions.list.size <= size) {
                suggestions
            } else {
                Suggestions(suggestions.range, suggestions.list.subList(0, size))
            }
        }
    }
}
