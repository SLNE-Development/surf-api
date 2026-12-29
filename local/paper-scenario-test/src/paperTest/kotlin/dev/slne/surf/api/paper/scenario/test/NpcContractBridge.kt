package dev.slne.surf.api.paper.scenario.test

import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.Hand
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Duration

/**
 * How one case of the NPC contract ended on the server.
 *
 * @property kind `passed`, `skipped` or `failed`
 * @property detail the reason of a skip or the trace of a failure
 */
internal data class NpcCaseOutcome(val kind: String, val detail: String)

/**
 * The test's end of the connection to the NPC contract in the server: it lets bots of [scenario]
 * do what the players of a case ask for and reports what their clients show.
 *
 * A message is the number of its fields and then each field, as the probe's `NpcBridge` sends it.
 */
internal class NpcContractBridge(private val scenario: ScenarioServer) : AutoCloseable {

    private val serverSocket = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        .apply { soTimeout = REQUEST_TIMEOUT.toMillis().toInt() }

    private val bots = HashMap<String, Bot>()

    val port: Int get() = serverSocket.localPort

    /**
     * Answers the requests of one case until it ends, and disconnects its bots.
     */
    fun serve(): NpcCaseOutcome {
        try {
            return serverSocket.accept().use(::answerRequests)
        } finally {
            disconnectBots()
        }
    }

    override fun close() {
        disconnectBots()
        serverSocket.close()
    }

    private fun answerRequests(socket: Socket): NpcCaseOutcome {
        socket.soTimeout = REQUEST_TIMEOUT.toMillis().toInt()
        val input = DataInputStream(socket.getInputStream().buffered())
        val output = DataOutputStream(socket.getOutputStream().buffered())

        while (true) {
            val request = List(input.readInt()) { input.readUTF() }
            if (request.first() == "done") return NpcCaseOutcome(request[1], request[2])

            write(output, replyTo(request))
        }
    }

    private fun write(output: DataOutputStream, fields: List<String>) {
        output.writeInt(fields.size)
        for (field in fields) {
            output.writeUTF(field)
        }
        output.flush()
    }

    private fun replyTo(request: List<String>): List<String> {
        return try {
            listOf("ok") + answer(request.first(), request.drop(1))
        } catch (failure: Throwable) {
            listOf("error", failure.toString())
        }
    }

    private fun answer(request: String, arguments: List<String>): List<String> {
        val name = arguments.first()

        when (request) {
            "join" -> bots[name] = scenario.connect(name)
            "quit" -> {
                bot(name).disconnect()
                bots.remove(name)
            }

            "await-position" -> {
                val (x, y, z) = arguments.drop(1).map(String::toDouble)
                bot(name).awaitPosition(x, y, z)
            }

            "view" -> return encode(bot(name).clientWorld.npcs())
            "click" -> click(
                bot = bot(name),
                entityId = arguments[1].toInt(),
                type = arguments[2],
                handsWithItems = arguments[3].split(','),
            )

            "use" -> bot(name).useItem(Hand.valueOf(arguments[1]))
            else -> throw IllegalArgumentException("no request $request")
        }

        return emptyList()
    }

    private fun click(bot: Bot, entityId: Int, type: String, handsWithItems: List<String>) {
        if (type == "LEFT_CLICK") {
            bot.attack(entityId)
            return
        }

        for (hand in Hand.entries) {
            bot.interact(entityId, hand)

            if (hand.name in handsWithItems) {
                bot.useItem(hand)
            }
        }
    }

    private fun encode(view: NpcView): List<String> {
        return buildList {
            add(view.strayNameTags.toString())
            add(view.mannequins.size.toString())

            for (npc in view.mannequins) {
                add(npc.entityId.toString())
                add(npc.worldName)
                add(npc.position.x.toString())
                add(npc.position.y.toString())
                add(npc.position.z.toString())
                add(npc.headYaw.toString())
                add(npc.pitch.toString())
                add(npc.nameTag?.let(GsonComponentSerializer.gson()::serialize).orEmpty())
                add(npc.hasNameTagBackground.toString())
                add(npc.textures)
                add(npc.signature)
                add(npc.shownSkinParts.toString())
                add(npc.pose.name)
                add(npc.scale.toString())
                add(npc.equipment.entries.joinToString(",") { (slot, item) -> "$slot:$item" })
                add(npc.animations.joinToString(","))
            }
        }
    }

    private fun bot(name: String): Bot = bots.getValue(name)

    private fun disconnectBots() {
        for (bot in bots.values) {
            bot.close()
        }
        bots.clear()
    }

    private companion object {
        /**
         * Longer than the case waits for the unload of a chunk between two requests.
         */
        val REQUEST_TIMEOUT: Duration = Duration.ofSeconds(90)
    }
}
