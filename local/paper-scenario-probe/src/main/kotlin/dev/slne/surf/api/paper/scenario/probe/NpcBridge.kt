package dev.slne.surf.api.paper.scenario.probe

import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.Socket

/**
 * The server's end of the connection to the scenario test that drives the bots of an NPC contract
 * case. It is a socket, so that an exchange takes no server tick.
 *
 * A message is the number of its fields and then each field. The first field of a request names
 * it, the first field of a reply is `ok` or `error`.
 *
 * Not thread-safe: the thread of the case owns it.
 */
internal class NpcBridge(port: Int) : AutoCloseable {

    private val socket = Socket(InetAddress.getLoopbackAddress(), port)
        .apply { soTimeout = REPLY_TIMEOUT_MILLIS }

    private val input = DataInputStream(socket.getInputStream().buffered())
    private val output = DataOutputStream(socket.getOutputStream().buffered())

    /**
     * Sends a request and waits for its reply.
     *
     * @return the fields of the reply after `ok`
     * @throws IllegalStateException if the test could not do what was asked
     */
    fun request(vararg fields: Any): List<String> {
        send(*fields)

        val reply = List(input.readInt()) { input.readUTF() }
        check(reply.first() == "ok") { "The test could not ${fields.first()}: ${reply.last()}" }

        return reply.drop(1)
    }

    fun send(vararg fields: Any) {
        output.writeInt(fields.size)
        for (field in fields) {
            output.writeUTF(field.toString())
        }
        output.flush()
    }

    override fun close() {
        socket.close()
    }

    private companion object {
        const val REPLY_TIMEOUT_MILLIS = 60_000
    }
}
