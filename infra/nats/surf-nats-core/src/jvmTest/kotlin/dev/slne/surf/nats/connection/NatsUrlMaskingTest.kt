package dev.slne.surf.nats.connection

import dev.slne.surf.nats.TestNatsServer
import dev.slne.surf.nats.config.NatsConfig
import dev.slne.surf.nats.eventually
import dev.slne.surf.nats.runtime.ConnectRules
import io.nats.client.Nats
import io.nats.client.Options
import kotlinx.coroutines.runBlocking
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

class NatsUrlMaskingTest {

    private val user = "surf-user"
    private val password = "s3cret-pass"

    @Test
    fun `connection events do not log the user info of the server URL`() {
        val authority = TestNatsServer.url.removePrefix("nats://")
        val capture = LogCapture().also(LogCapture::start)

        try {
            val options = Options.builder()
                .server("nats://$user:$password@$authority")
                .connectionListener(NatsConnectionLogger())
                .build()
            val connection = Nats.connect(options)
            runBlocking { eventually("opened line") { capture.has("opened") } }
            connection.close()
            runBlocking { eventually("closed line") { capture.has("closed") } }
        } finally {
            capture.stop()
        }

        val lines = capture.messages()
        assertTrue(lines.any { "NATS connection" in it }, "no connection line was logged")
        assertFalse(lines.any { password in it || user in it }, "user info was logged: $lines")
        assertTrue(lines.any { "nats://***@$authority" in it }, "masked URL missing: $lines")
    }

    @Test
    fun `a failed connect does not report the user info of the server URL`() {
        val options = Options.builder()
            .server("nats://$user:$password@127.0.0.1:1")
            .build()

        val failure = assertFailsWith<IOException> { NatsConnectionManager.open(options) }

        assertFalse(password in failure.toString(), "user info was reported: $failure")
        assertNull(failure.cause)
        assertContains(failure.message.orEmpty(), "nats://***@127.0.0.1:1")
    }

    @Test
    fun `an invalid server URL is reported without its user info`() {
        val config = NatsConfig(servers = listOf("nats://$user:$password@:4222"))

        val failure = assertFailsWith<IllegalStateException> { config.validate() }

        assertFalse(password in failure.toString(), "user info was reported: $failure")
        assertNull(failure.cause)
        assertTrue(
            failure.message.orEmpty().startsWith("Invalid NATS server URI: nats://***@:4222"),
            "server missing: ${failure.message}",
        )
    }

    @Test
    fun `user and password are masked and scheme, host and port stay`() {
        assertEquals(
            "nats://***@nats.example.com:4222",
            ConnectRules.maskUserInfo("nats://$user:$password@nats.example.com:4222"),
        )
    }

    @Test
    fun `a token as user-info is masked`() {
        assertEquals(
            "tls://***@127.0.0.1:4222",
            ConnectRules.maskUserInfo("tls://$password@127.0.0.1:4222"),
        )
    }

    @Test
    fun `a URL without user-info is unchanged`() {
        for (url in listOf("nats://localhost:4222", "localhost:4222", "nats://[::1]:4222", "")) {
            assertEquals(url, ConnectRules.maskUserInfo(url))
        }
    }

    @Test
    fun `an IPv6 host stays readable`() {
        assertEquals(
            "nats://***@[::1]:4222",
            ConnectRules.maskUserInfo("nats://$user:$password@[::1]:4222"),
        )
    }

    @Test
    fun `a URL without scheme is masked`() {
        assertEquals("***@host:4222", ConnectRules.maskUserInfo("$user:$password@host:4222"))
    }

    @Test
    fun `a URL that does not parse is masked without leaving a part of the user-info`() {
        for (url in listOf("nats://$user:pa@ss/word@host:4222", "nats://$user:pa ss@host:4222")) {
            assertEquals("nats://***@host:4222", ConnectRules.maskUserInfo(url))
        }
    }

    @Test
    fun `every URL of a message is masked`() {
        val message = "Unable to connect to NATS servers: " +
            "[nats://$user:$password@a:4222, nats://$password@[::1]:4222, nats://c:4222]"

        assertEquals(
            "Unable to connect to NATS servers: " +
                "[nats://***@a:4222, nats://***@[::1]:4222, nats://c:4222]",
            ConnectRules.maskUserInfoInText(message),
        )
    }

    private class LogCapture :
        AbstractAppender("nats-url-masking", null, null, true, Property.EMPTY_ARRAY) {

        private val events = CopyOnWriteArrayList<LogEvent>()

        private val context = LoggerContext.getContext(false)

        override fun append(event: LogEvent) {
            events += event.toImmutable()
        }

        fun messages(): List<String> = events.map { event -> event.message.formattedMessage }

        fun has(text: String): Boolean = messages().any { message -> text in message }

        override fun start() {
            super.start()
            context.configuration.rootLogger.addAppender(this, null, null)
            context.updateLoggers()
        }

        override fun stop() {
            context.configuration.rootLogger.removeAppender(name)
            context.updateLoggers()
            super.stop()
        }
    }
}
