package dev.slne.surf.api.minestom.server.impl.command.surf

import dev.slne.surf.api.minestom.permission.MinestomPermissions
import dev.slne.surf.api.minestom.permission.PermissionProvider
import dev.slne.surf.api.minestom.player.SurfMinestomPlayer
import dev.slne.surf.api.minestom.server.impl.command.connectPlayer
import dev.slne.surf.api.minestom.server.impl.player.NoSignedChat
import dev.slne.surf.api.spring.SurfContexts
import net.kyori.adventure.text.Component
import net.kyori.adventure.util.TriState
import net.minestom.server.event.player.PlayerPacketEvent
import net.minestom.server.instance.Instance
import net.minestom.server.network.packet.client.play.ClientTabCompletePacket
import net.minestom.server.network.packet.server.SendablePacket
import net.minestom.server.network.packet.server.play.DeclareCommandsPacket
import net.minestom.server.network.packet.server.play.SystemChatPacket
import net.minestom.server.network.packet.server.play.TabCompletePacket
import net.minestom.server.network.player.GameProfile
import net.minestom.server.network.player.PlayerConnection
import net.minestom.testing.Env
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A surf player that records what the server sends it.
 */
internal class RecordingPlayer(
    connection: PlayerConnection,
    profile: GameProfile,
    val permissions: Set<String>,
) : SurfMinestomPlayer(connection, profile) {
    val sent = CopyOnWriteArrayList<SendablePacket>()

    /**
     * The futures of the tab completion requests, by transaction id.
     */
    val completions = ConcurrentHashMap<Int, CompletableFuture<TabCompletePacket>>()

    val messages: List<Component>
        get() = sent.filterIsInstance<SystemChatPacket>().map { packet -> packet.message() }

    val declarations: List<DeclareCommandsPacket>
        get() = sent.filterIsInstance<DeclareCommandsPacket>()

    override fun sendPacket(packet: SendablePacket) {
        sent.add(packet)
        if (packet is TabCompletePacket) {
            completions[packet.transactionId()]?.complete(packet)
        }
        super.sendPacket(packet)
    }
}

/**
 * Returns a new [RecordingPlayer] in [instance] that holds exactly [permissions].
 */
internal fun Env.recordingPlayer(
    instance: Instance,
    permissions: Set<String> = emptySet(),
): RecordingPlayer {
    MinestomPermissions.installProvider(RECORDED_PERMISSIONS)
    process().connection().setPlayerProvider { connection, profile ->
        RecordingPlayer(connection, profile, permissions)
    }

    return try {
        connectRecorded(instance)
    } finally {
        process().connection().setPlayerProvider(null)
    }
}

/**
 * Connects a player to [instance] whose provider creates a [RecordingPlayer].
 */
internal fun Env.connectRecorded(instance: Instance): RecordingPlayer {
    val profile = GameProfile(UUID.randomUUID(), "Recorded")

    return connectPlayer(createConnection(profile), instance) as RecordingPlayer
}

/**
 * Asks the server to complete [text] as [player], like a client does.
 *
 * @return the response, which completes once the server sends it
 */
internal fun Env.requestCompletion(
    player: RecordingPlayer,
    transactionId: Int,
    text: String,
): CompletableFuture<TabCompletePacket> {
    val response = CompletableFuture<TabCompletePacket>()
    player.completions[transactionId] = response
    val packet = ClientTabCompletePacket(transactionId, text)
    process().eventHandler().call(PlayerPacketEvent(player, packet))

    return response
}

/**
 * Installs a root context with what a surf player asks for, for a test without a surf server.
 * [uninstallPlayerRoot] removes it.
 */
internal fun installPlayerRoot(
    configure: (AnnotationConfigApplicationContext) -> Unit = {},
): AnnotationConfigApplicationContext {
    val context = AnnotationConfigApplicationContext()
    context.beanFactory.registerSingleton("signedChat", NoSignedChat())
    configure(context)
    context.refresh()
    SurfContexts.install(context)

    return context
}

internal fun uninstallPlayerRoot(context: AnnotationConfigApplicationContext) {
    SurfContexts.uninstall()
    context.close()
}

/**
 * Returns the lines the client is shown from the root command [label] on, each as the names of its
 * nodes joined by spaces, with arguments as `<name>`.
 */
internal fun DeclareCommandsPacket.linesOf(label: String): List<String> {
    val root = nodes()[rootIndex()]
    val command = root.children()
        .map { index -> nodes()[index] }
        .singleOrNull { node -> node.name() == label }
        ?: return emptyList()

    return linesBelow(command, parent = "")
}

private fun DeclareCommandsPacket.linesBelow(
    node: DeclareCommandsPacket.Node,
    parent: String,
): List<String> {
    val type = node.flags().toInt() and DeclareCommandsPacket.NODE_TYPE
    val isArgument = type == DeclareCommandsPacket.TYPE_ARGUMENT
    val segment = if (isArgument) "<${node.name()}>" else node.name()
    val line = if (parent.isEmpty()) segment else "$parent $segment"

    return listOf(line) + node.children().flatMap { child -> linesBelow(nodes()[child], line) }
}

private val RECORDED_PERMISSIONS = PermissionProvider { player, permission ->
    TriState.byBoolean((player as? RecordingPlayer)?.permissions?.contains(permission) == true)
}
