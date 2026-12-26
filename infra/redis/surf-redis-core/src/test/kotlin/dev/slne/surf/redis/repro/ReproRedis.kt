package dev.slne.surf.redis.repro

import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.redis.*
import dev.slne.surf.redis.internal.RedissonConfigDetails
import dev.slne.surf.redis.sync.AbstractStreamSyncStructure
import dev.slne.surf.redis.sync.StreamVersionTracker
import io.mockk.every
import io.mockk.mockk
import io.netty.channel.EventLoopGroup
import kotlinx.serialization.modules.EmptySerializersModule
import org.redisson.client.codec.StringCodec
import org.redisson.config.Config
import org.redisson.config.Protocol
import org.redisson.misc.RedisURI
import org.springframework.context.ApplicationContext
import org.testcontainers.containers.GenericContainer
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Path
import java.util.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Test harness of the FR reproduction tests: one Redis container per JVM and a root context that
 * hands surf-redis its process-wide components.
 *
 * The provider delegates to the production [RedisComponentProviderImpl] and only replaces the
 * Redisson configuration, which reads a config file through the root config beans. Every
 * [RedisApi] created through [Nodes] acts as a node of its own, because each sync structure and
 * cache draws its own origin.
 */
internal object ReproRedis {

    private const val REDIS_PORT = 6379

    val container: GenericContainer<*> by lazy {
        GenericContainer("redis:7.4-alpine")
            .withExposedPorts(REDIS_PORT)
            .also { it.start() }
    }

    private val provider = ReproComponentProvider(RedisComponentProviderImpl())

    init {
        val root = mockk<ApplicationContext>()
        every { root.getBean(RedisComponentProvider::class.java) } returns provider
        every { root.getBean(RedisInstance::class.java) } returns ReproRedisInstance()
        SurfContexts.install(root)
    }

    val redisUri: RedisURI
        get() = RedisURI("redis://${container.host}:${container.getMappedPort(REDIS_PORT)}")

    fun uniqueId(prefix: String): String = "$prefix-${UUID.randomUUID().toString().take(8)}"

    /**
     * Returns the part of an `XREAD` that names [streamKey].
     */
    fun streamReadOf(streamKey: String): String {
        return "\r\nSTREAMS\r\n\$${streamKey.length}\r\n$streamKey\r\n"
    }

    /**
     * Appends a stream event of [version] from a node that does not exist to [streamKey], publishes
     * its wakeup and stalls every write command for [millis] milliseconds, all in one write to the
     * socket so that no poll can run in between.
     *
     * A node whose version tracker is not at `version - 1` resyncs when its poll reads the event.
     */
    fun appendEventThenPauseWrites(streamKey: String, version: Long, millis: Long) {
        val message = "$version\u0000node-x\u00000\u0000\"unused\""

        sendAtOnce(
            listOf("XADD", streamKey, "*", "T", "A", "M", message),
            wakeupOf(streamKey),
            listOf("CLIENT", "PAUSE", millis.toString(), "WRITE"),
        ) { input ->
            val streamId = input.readLine()
            input.readLine()
            input.readLine()
            val pauseReply = input.readLine()
            check(streamId.startsWith("$") && pauseReply == "+OK") {
                "XADD or CLIENT PAUSE failed: $streamId $pauseReply"
            }
        }
    }

    /**
     * Publishes a wakeup of the stream of [structure] as a node that does not exist, so that its
     * poll loop reads now instead of with its next fallback.
     */
    fun wakeUp(structure: Any) {
        val streamKey = structure.readSyncStructureField("streamKey") as String

        sendAtOnce(wakeupOf(streamKey)) { input ->
            val reply = input.readLine()
            check(reply.startsWith(":")) { "PUBLISH failed: $reply" }
        }
    }

    private fun wakeupOf(streamKey: String): List<String> {
        return listOf("PUBLISH", "surf-redis:sync:wakeup", "$streamKey\u0000node-x")
    }

    private fun sendAtOnce(vararg commands: List<String>, readReplies: (BufferedReader) -> Unit) {
        Socket(container.host, container.getMappedPort(REDIS_PORT)).use { socket ->
            val request = ByteArrayOutputStream()

            for (command in commands) {
                request.write("*${command.size}\r\n".toByteArray())

                for (argument in command) {
                    val bytes = argument.toByteArray()
                    request.write("\$${bytes.size}\r\n".toByteArray())
                    request.write(bytes)
                    request.write("\r\n".toByteArray())
                }
            }

            socket.getOutputStream().write(request.toByteArray())
            socket.getOutputStream().flush()
            readReplies(socket.getInputStream().bufferedReader())
        }
    }

    /**
     * A TCP proxy in front of the Redis container that holds back chosen requests and replies
     * until the test releases them.
     *
     * A command whose reply is held runs on the server immediately; only its reply reaches the
     * client late. A held request reaches the server late. Traffic that follows on the same
     * connection queues up behind a held request or reply. [close] releases every hold.
     */
    class ReplyHoldingProxy : AutoCloseable {
        private val server = ServerSocket(
            ANY_FREE_PORT,
            ACCEPT_BACKLOG,
            InetAddress.getLoopbackAddress(),
        )
        private val commandHold = AtomicReference<ReplyHold?>(null)
        private val contentHold = AtomicReference<ReplyHold?>(null)
        private val requestHold = AtomicReference<ReplyHold?>(null)
        private val holds = ConcurrentLinkedQueue<ReplyHold>()
        private val requests = ConcurrentLinkedQueue<StringBuffer>()
        private val sockets = ConcurrentLinkedQueue<Socket>()

        val redisUri: RedisURI = RedisURI("redis://127.0.0.1:${server.localPort}")

        init {
            thread(isDaemon = true, name = "repro-proxy-acceptor") {
                while (!server.isClosed) {
                    val client = try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }

                    connect(client)
                }
            }
        }

        /**
         * Holds the reply to the next [command] that any proxied connection sends.
         *
         * [ReplyHold.reached] opens as soon as the proxy has forwarded the command.
         */
        fun holdReplyTo(command: String): ReplyHold = arm(commandHold, command)

        /**
         * Holds the first reply on any proxied connection whose bytes contain [marker].
         *
         * [ReplyHold.reached] opens when that reply has arrived at the proxy.
         */
        fun holdReplyContaining(marker: String): ReplyHold = arm(contentHold, marker)

        /**
         * Holds back the first request on any proxied connection whose bytes contain [marker].
         *
         * [ReplyHold.reached] opens when that request has arrived at the proxy.
         */
        fun holdRequestContaining(marker: String): ReplyHold = arm(requestHold, marker)

        /**
         * Returns how often [marker] occurs in the requests that have reached the proxy.
         */
        fun countRequestsContaining(marker: String): Int {
            return requests.sumOf { sent -> sent.toString().split(marker).size - 1 }
        }

        /**
         * Closes every connection that the proxy holds. It accepts new ones afterwards.
         */
        fun dropConnections() {
            while (true) {
                val socket = sockets.poll() ?: break
                socket.close()
            }
        }

        private fun arm(pending: AtomicReference<ReplyHold?>, marker: String): ReplyHold {
            val hold = ReplyHold(marker)
            holds += hold
            pending.set(hold)

            return hold
        }

        private fun connect(client: Socket) {
            val upstream = Socket(container.host, container.getMappedPort(REDIS_PORT))
            val nextReplyHold = AtomicReference<ReplyHold?>(null)
            val sent = StringBuffer()
            requests += sent
            sockets += client
            sockets += upstream

            thread(isDaemon = true, name = "repro-proxy-request") {
                pump(client, upstream) { chunk ->
                    sent.append(chunk.toString(Charsets.ISO_8859_1))

                    val heldRequest = requestHold.takeIfContainedIn(chunk)

                    if (heldRequest != null) {
                        heldRequest.reached.countDown()
                        heldRequest.awaitRelease()
                    }

                    val hold = commandHold.takeIfContainedIn(chunk)

                    if (hold != null) {
                        nextReplyHold.set(hold)
                        hold.reached.countDown()
                    }
                }
            }
            thread(isDaemon = true, name = "repro-proxy-reply") {
                pump(upstream, client) { chunk ->
                    val commandReplyHold = nextReplyHold.getAndSet(null)

                    if (commandReplyHold != null) {
                        commandReplyHold.awaitRelease()
                    }

                    val hold = contentHold.takeIfContainedIn(chunk)

                    if (hold != null) {
                        hold.reached.countDown()
                        hold.awaitRelease()
                    }
                }
            }
        }

        private fun AtomicReference<ReplyHold?>.takeIfContainedIn(chunk: ByteArray): ReplyHold? {
            val hold = get() ?: return null
            val isContained = chunk.toString(Charsets.ISO_8859_1).contains(hold.marker)

            return if (isContained && compareAndSet(hold, null)) hold else null
        }

        private fun pump(from: Socket, to: Socket, beforeForward: (ByteArray) -> Unit) {
            val buffer = ByteArray(BUFFER_SIZE)

            try {
                val input = from.getInputStream()
                val output = to.getOutputStream()

                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break

                    val chunk = buffer.copyOf(read)
                    beforeForward(chunk)
                    output.write(chunk)
                    output.flush()
                }
            } catch (_: IOException) {
            } finally {
                from.close()
                to.close()
            }
        }

        override fun close() {
            for (hold in holds) {
                hold.release()
            }

            server.close()
        }

        private companion object {
            const val ANY_FREE_PORT = 0
            const val ACCEPT_BACKLOG = 50
            const val BUFFER_SIZE = 16 * 1024
        }
    }

    /**
     * A request or reply that [ReplyHoldingProxy] holds back until [release] is called, at most
     * [MAX_HOLD_SECONDS] seconds.
     */
    class ReplyHold internal constructor(val marker: String) {
        val reached = CountDownLatch(1)
        private val released = CountDownLatch(1)

        fun release() {
            released.countDown()
        }

        internal fun awaitRelease() {
            released.await(MAX_HOLD_SECONDS, TimeUnit.SECONDS)
        }

        private companion object {
            const val MAX_HOLD_SECONDS = 10L
        }
    }

    class Nodes : AutoCloseable {
        private val apis = ArrayList<OwnedRedisApi>()

        /**
         * Creates a [RedisApi] for the Redis at [redisUri], builds its structures and caches with
         * [configure], and connects it.
         *
         * @param retryAttempts how often Redisson resends a command of this node, or `null` for
         * the Redisson default
         * @param eventLoopGroup the event loops of the client of this node, or `null` for those of
         * the process; it only takes effect when the node creates the client of its [redisUri]
         */
        fun connect(
            pluginName: String,
            redisUri: RedisURI = ReproRedis.redisUri,
            retryAttempts: Int? = null,
            eventLoopGroup: EventLoopGroup? = null,
            configure: RedisApi.() -> Unit,
        ): RedisApi {
            val api = provider.withOverrides(retryAttempts, eventLoopGroup) {
                RedisApi.create(redisUri, pluginName, EmptySerializersModule())
            }
            apis += api

            api.configure()
            api.freezeAndConnect()

            return api
        }

        override fun close() {
            for (api in apis) {
                try {
                    api.disconnect()
                } catch (_: Throwable) {
                }
            }
        }
    }
}

internal class ReproRedisInstance : RedisInstance() {
    override val dataPath: Path = createTempDirectory("surf-redis-repro")

    override fun tryExtractPluginNameFromClass(clazz: Class<*>): String = "repro"
}

internal class ReproComponentProvider(
    private val delegate: RedisComponentProvider,
) : RedisComponentProvider by delegate {
    private val retryAttemptsOverride = ThreadLocal<Int>()
    private val eventLoopGroupOverride = ThreadLocal<EventLoopGroup>()

    /**
     * Runs [block], whose Redisson configurations resend a command [retryAttempts] times and use
     * [eventLoopGroup], each unless it is `null`.
     */
    fun <T> withOverrides(retryAttempts: Int?, eventLoopGroup: EventLoopGroup?, block: () -> T): T {
        retryAttemptsOverride.set(retryAttempts)
        eventLoopGroupOverride.set(eventLoopGroup)

        try {
            return block()
        } finally {
            retryAttemptsOverride.remove()
            eventLoopGroupOverride.remove()
        }
    }

    override fun createRedissonConfig(details: RedissonConfigDetails): Config {
        val uri = details.redisURI

        return Config()
            .setExecutor(redissonExecutorService)
            .setTransportMode(TransportInfo.instance.redissonTransportMode)
            .setEventLoopGroup(eventLoopGroupOverride.get() ?: eventLoopGroup)
            .setProtocol(Protocol.RESP3)
            .apply {
                useSingleServer()
                    .setConnectionMinimumIdleSize(2)
                    .setConnectionPoolSize(8)
                    .setClientName("surf-redis-repro")
                    .setAddress("${uri.scheme}://${uri.host}:${uri.port}")

                val retryAttempts = retryAttemptsOverride.get()

                if (retryAttempts != null) {
                    useSingleServer().setRetryAttempts(retryAttempts)
                }
            }
    }
}

/**
 * Runs [write], which changes the data of a sync structure, and advances the version under
 * [versionKey] without appending a stream event, so that only a snapshot can bring the change to
 * a local view.
 */
internal fun RedisApi.commitWithoutEvent(versionKey: String, write: RedisApi.() -> Unit) {
    write()
    redisson.getAtomicLong(versionKey).incrementAndGet()
}

/**
 * Sends a blocking read of the empty list [key], which keeps its connection out of the pool.
 *
 * Redisson sends the next command over the connection it used last, where it would queue behind a
 * held request or reply. With that connection taken, the next command uses another one.
 */
internal fun RedisApi.occupyHeldConnection(key: String) {
    redisson.getBlockingQueue<String>(key, StringCodec.INSTANCE).pollAsync(3, TimeUnit.SECONDS)
}

/**
 * Reads the raw string stored under [key], bypassing every sync structure.
 */
internal fun RedisApi.rawGet(key: String): String? {
    return redisson.getBucket<String>(key, StringCodec.INSTANCE).get()
}

/**
 * Reads the raw hash field [field] stored under [key], bypassing every sync structure.
 */
internal fun RedisApi.rawHashGet(key: String, field: String): String? {
    return redisson.getMap<String, String>(key, StringCodec.INSTANCE)[field]
}

/**
 * Reads the raw list stored under [key], bypassing every sync structure.
 */
internal fun RedisApi.rawList(key: String): List<String> {
    return redisson.getList<String>(key, StringCodec.INSTANCE).readAll()
}

/**
 * Reads the raw set stored under [key], bypassing every cache and sync structure.
 */
internal fun RedisApi.rawSet(key: String): Set<String> {
    return redisson.getSet<String>(key, StringCodec.INSTANCE).readAll()
}

/**
 * Returns the number of snapshots a sync structure has applied, which changes with every resync.
 */
internal fun Any.resyncEpoch(): Long {
    return (readSyncStructureField("versions") as StreamVersionTracker).epoch
}

/**
 * Returns the stream version a sync structure has tracked.
 */
internal fun Any.trackedVersion(): Long {
    return (readSyncStructureField("versions") as StreamVersionTracker).current
}

/**
 * Returns whether a sync structure has requested a resync that has not finished.
 */
internal fun Any.isResyncPending(): Boolean {
    return (readSyncStructureField("resyncRequested") as AtomicBoolean).get() ||
        (readSyncStructureField("resyncInFlight") as AtomicBoolean).get()
}

/**
 * Returns the value of the private field [name] that a sync structure inherits from
 * [AbstractStreamSyncStructure].
 */
internal fun Any.readSyncStructureField(name: String): Any? {
    val field = AbstractStreamSyncStructure::class.java.getDeclaredField(name)
    field.isAccessible = true

    return field.get(this)
}

/**
 * Runs [rounds] rounds in which one thread per entry of [writes] calls its write for the round at
 * the same instant, and calls [verify] after every write of the round returned.
 */
internal fun raceRounds(
    rounds: Int,
    writes: List<(round: Int) -> Unit>,
    verify: (round: Int) -> Unit,
) {
    val executor = Executors.newFixedThreadPool(writes.size)

    try {
        for (round in 1..rounds) {
            val barrier = CyclicBarrier(writes.size)
            val jobs = writes.map { write ->
                executor.submit {
                    barrier.await()
                    write(round)
                }
            }

            for (job in jobs) {
                job.get(10, TimeUnit.SECONDS)
            }

            verify(round)
        }
    } finally {
        executor.shutdownNow()
    }
}

/**
 * Asserts that the proxy reaches [hold] within three seconds.
 */
internal fun assertReached(hold: ReproRedis.ReplyHold, message: String) {
    assertTrue(hold.reached.await(3, TimeUnit.SECONDS), message)
}

/**
 * Polls [condition] until it holds or [timeout] elapses.
 *
 * @return whether the condition held
 */
internal fun awaitCondition(timeout: Duration = 4.seconds, condition: () -> Boolean): Boolean {
    val deadline = System.nanoTime() + timeout.inWholeNanoseconds

    while (System.nanoTime() < deadline) {
        if (condition()) return true

        Thread.sleep(50)
    }

    return condition()
}
