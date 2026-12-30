package dev.slne.surf.microservice.runtime.command.transport

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.nio.file.Path

/**
 * Speaks the wire format of `microservicectl`
 * (`tooling/gradle-plugin/src/main/resources/microservicectl`) with the service at [socketPath].
 */
internal class CommandSocketClient(val socketPath: Path) {

    data class Response(val lines: List<String>, val exitCode: Int)

    fun connect(): SocketChannel {
        val channel = SocketChannel.open(StandardProtocolFamily.UNIX)
        channel.connect(UnixDomainSocketAddress.of(socketPath))

        return channel
    }

    fun writeRequest(output: DataOutputStream, command: List<String>) {
        output.writeInt(MAGIC)
        output.writeInt(VERSION)
        output.writeInt(command.size)

        for (argument in command) {
            val bytes = argument.toByteArray(Charsets.UTF_8)
            output.writeInt(bytes.size)
            output.write(bytes)
        }

        output.flush()
    }

    fun send(vararg command: String): Response = exchange { output ->
        writeRequest(output, command.asList())
    }

    fun exchange(writeRequest: (DataOutputStream) -> Unit): Response {
        return connect().use { channel ->
            val output = DataOutputStream(Channels.newOutputStream(channel))
            writeRequest(output)
            output.flush()

            readResponse(DataInputStream(BufferedInputStream(Channels.newInputStream(channel))))
        }
    }

    private fun readResponse(input: DataInputStream): Response {
        val lines = ArrayList<String>()

        while (true) {
            when (val type = input.readByte().toInt()) {
                STANDARD_OUTPUT -> lines += "OUT ${readString(input)}"
                STANDARD_ERROR -> lines += "ERR ${readString(input)}"
                COMPLETED -> return Response(lines, input.readInt())
                else -> error("Unknown response type $type")
            }
        }
    }

    private fun readString(input: DataInputStream): String {
        val bytes = ByteArray(input.readInt())
        input.readFully(bytes)

        return String(bytes, Charsets.UTF_8)
    }

    private companion object {
        const val MAGIC = 0x53555246
        const val VERSION = 1
        const val STANDARD_OUTPUT = 1
        const val STANDARD_ERROR = 2
        const val COMPLETED = 3
    }
}
