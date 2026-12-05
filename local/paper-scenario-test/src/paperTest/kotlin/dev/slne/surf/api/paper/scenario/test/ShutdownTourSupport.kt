package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.ProbeProtocol
import dev.slne.surf.api.paper.scenario.test.ThreadDumps.Companion.DUMP_TIMEOUT
import dev.slne.surf.api.paper.scenario.test.ThreadDumps.Companion.KNOWN_REDIS_GLOBAL_EXECUTOR_LEAK
import dev.slne.surf.api.paper.scenario.test.ThreadDumps.Companion.REDIS_GLOBAL_EXECUTOR_CLASS
import dev.slne.surf.api.paper.server.harness.BrokerContainers
import dev.slne.surf.api.paper.server.harness.PaperServer
import dev.slne.surf.api.paper.server.harness.PaperServerInputs
import dev.slne.surf.api.paper.server.harness.ServerDirectory
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.readText

/**
 * A server for the shutdown tour: surf-api, the probe with its Redis and scheduled-task beans
 * switched on, and a plugin that serves a NATS service, together with Redis and NATS in Docker.
 *
 * It lives in a server directory of its own, so the tour never touches the world of the other
 * scenarios.
 */
class TourServer private constructor(
    val server: PaperServer,
    val probe: Probe,
    val inputs: PaperServerInputs,
    private val brokers: BrokerContainers,
) : AutoCloseable {

    private val bots = mutableListOf<Bot>()

    /**
     * Joins a bot as [name] and waits until the server saw it join.
     */
    fun connect(name: String): Bot {
        val from = server.mark()
        val bot = Bot.connect(name, server.directory.port)

        bots += bot
        probe.awaitEvent(ProbeProtocol.JOIN, name, from)

        return bot
    }

    override fun close() {
        for (bot in bots) {
            bot.close()
        }

        server.stop()
        brokers.close()
    }

    companion object {

        private const val TOUR_PLUGINS = "tourPlugins"

        private val PROPERTIES = mapOf(
            "level-name" to "world",
            "level-type" to "minecraft:flat",
            "generate-structures" to "false",
            "difficulty" to "peaceful",
            "max-players" to "20",
            "motd" to "surf-api shutdown tour",
        )

        private val INTERESTING = listOf(
            "surf-paper-api",
            "SurfScenarioProbe",
            "SurfNatsTestPaper",
            ProbeProtocol.MARKER,
            "PluginContextException",
            "UnsatisfiedDependencyException",
        )

        /**
         * Assembles the server, starts the brokers and the server, and waits until it started.
         */
        fun start(): TourServer {
            val inputs = PaperServerInputs.fromSystemProperties()
            val directory = ServerDirectory.assemble(
                inputs.workDir.resolve("shutdown-server"),
                inputs.serverJar(),
                inputs.thirdPartyPlugins() + inputs.pluginJars() + inputs.pluginJars(TOUR_PLUGINS),
                properties = PROPERTIES,
                freshWorld = true,
            )
            val brokers = BrokerContainers.start()
            val server = PaperServer(
                directory = directory,
                javaLauncher = inputs.javaLauncher,
                jvmArgs = inputs.jvmArgs,
                environment = brokers.environment + ("SURF_SCENARIO_TOUR" to "true"),
                interesting = INTERESTING,
            )
            val tourServer = TourServer(server, Probe(server), inputs, brokers)

            try {
                server.start()
                server.awaitStarted()
            } catch (failure: Throwable) {
                tourServer.close()
                throw failure
            }

            return tourServer
        }
    }
}

/**
 * Takes thread dumps of the server process with `jcmd` until it exits, and keeps all of them.
 *
 * The harness starts the server as a child of the test JVM and hides the process. `jcmd -l` lists
 * the Java processes of the machine by their main class or jar, and other worktrees run servers
 * with the same jar, so the server is the listed process that is also a descendant of this JVM.
 */
class ThreadDumps private constructor(
    private val jcmd: Path,
    private val pid: Long,
    private val server: PaperServer,
) {

    @Volatile
    private var running = true

    private val taken = CopyOnWriteArrayList<Dump>()

    private val thread = Thread(::collect, "tour-thread-dumps").apply { isDaemon = true }

    /**
     * Every successful dump, in the order it was taken.
     */
    val dumps: List<Dump> get() = taken

    /**
     * Starts taking dumps in the background.
     */
    fun start() {
        thread.start()
    }

    /**
     * Stops taking dumps and waits for the one in progress.
     */
    fun stop() {
        running = false
        thread.join(DUMP_TIMEOUT.toMillis() * 2)
    }

    /**
     * Takes one dump now, or returns `null` when it failed, for example because the process is
     * gone.
     */
    fun take(): Dump? {
        val lineCount = server.mark()
        val output = runJcmd(jcmd, pid.toString(), "Thread.print") ?: return null

        if ("Full thread dump" !in output) return null

        return Dump(lineCount, parseThreads(output), output)
    }

    private fun collect() {
        while (running) {
            val dump = take()

            if (dump != null) {
                taken += dump
            } else if (ProcessHandle.of(pid).isEmpty) {
                return
            } else {
                Thread.sleep(RETRY_MILLIS)
            }
        }
    }

    /**
     * A thread dump: how many console lines the run had logged when it was taken, and its threads.
     */
    class Dump(val lineCount: Int, val threads: List<DumpedThread>, val text: String) {

        /**
         * The non-daemon threads that no JVM, server or bundled third-party component is known to
         * own. A thread of surf-api or of a library it carries, and an unnamed pool thread whose
         * owner its stack does not show, counts as unexpected.
         */
        fun unexpectedThreads(): List<String> {
            return threads.filter { thread -> !thread.isDaemon && !thread.isKnownServerThread() }
                .map { thread -> thread.describe() }
        }

        /**
         * Every non-daemon thread with its top frames, for the report.
         */
        fun nonDaemonThreads(): List<String> {
            return threads.filter { thread -> !thread.isDaemon }
                .map { thread -> thread.describe() }
        }
    }

    /**
     * A thread of a dump with the frames of its stack, innermost first.
     */
    class DumpedThread(val name: String, val isDaemon: Boolean, val frames: List<String>) {

        /**
         * Whether the thread belongs to the JVM, Paper, Folia, SurfCanvas, LuckPerms, spark or
         * bStats.
         *
         * Named threads are matched by name. An unnamed `pool-N-thread-M` thread proves its owner
         * only through its frames: a frame of surf-api or of a library it carries rules it out,
         * and a pool that idles in the JDK's executor shows no owner at all.
         */
        fun isKnownServerThread(): Boolean {
            if (isKnownRedisGlobalExecutorLeak()) return true

            if (frames.any { frame -> SURF_FRAMES.any { frame.startsWith(it) } }) return false

            if (KNOWN_NAMES.any { it.matches(name) }) return true

            return UNNAMED_POOL.matches(name) &&
                frames.any { frame -> SERVER_FRAMES.any { frame.startsWith(it) } }
        }

        fun describe(): String {
            val owner = frames.firstOrNull { frame -> JDK_FRAMES.none { frame.startsWith(it) } }

            return if (owner == null) name else "$name at $owner"
        }

        /**
         * Whether the thread is the idle `GlobalEventExecutor` thread of surf-redis's shaded
         * Netty: [KNOWN_REDIS_GLOBAL_EXECUTOR_LEAK] by name, and waiting inside that class rather
         * than running a task.
         */
        private fun isKnownRedisGlobalExecutorLeak(): Boolean {
            val owner = frames.firstOrNull { frame -> JDK_FRAMES.none { frame.startsWith(it) } }

            return KNOWN_REDIS_GLOBAL_EXECUTOR_LEAK.matches(name) &&
                owner != null &&
                owner.startsWith(REDIS_GLOBAL_EXECUTOR_CLASS)
        }
    }

    companion object {

        private val DUMP_TIMEOUT: Duration = Duration.ofSeconds(20)

        private const val RETRY_MILLIS = 50L

        private val THREAD_HEADER = Regex("""^"(.+)" #\d+ (?:\[\d+] )?(daemon )?prio=""")

        private val FRAME = Regex("""^\s+at (\S+)\(""")

        private val UNNAMED_POOL = Regex("""pool-\d+-thread-\d+""")

        /**
         * The name of the non-daemon thread that surf-redis's shutdown leaves behind.
         *
         * This is a known surf-redis defect, not a property of the server: closing the Redisson
         * client makes its shaded Netty start the `GlobalEventExecutor` thread from a
         * `redisson-netty-thread` while the event loop group shuts down, and the thread lives for
         * up to a second after surf-api was disabled. The exception is temporary and the fix
         * ticket FX-161 removes it, together with [REDIS_GLOBAL_EXECUTOR_CLASS]. Any other
         * `globalEventExecutor` or Netty thread stays unexpected.
         */
        private val KNOWN_REDIS_GLOBAL_EXECUTOR_LEAK = Regex("""globalEventExecutor-\d+-\d+""")

        private const val REDIS_GLOBAL_EXECUTOR_CLASS =
            "dev.slne.surf.redis.shaded.io.netty.util.concurrent.GlobalEventExecutor."

        /**
         * The names of the non-daemon threads the JVM, Paper, Folia, SurfCanvas, LuckPerms, spark
         * and bStats own.
         *
         * `pool-8-thread-1` is the scheduler of Paper's own `com.destroystokyo.paper.Metrics`: a
         * JFR `ThreadStart` event shows `Server thread` starting it in `DedicatedServer.initServer`
         * before any plugin loads. Its idle frames name no owner, so the entry is exact: another
         * number or thread of an unnamed pool stays unexpected until its owner is proven.
         */
        private val KNOWN_NAMES = listOf(
            "DestroyJavaVM",
            "Server thread",
            "Craft Scheduler Thread - \\d+",
            "Craft Async Scheduler Management Thread",
            "Paper Async .+",
            "Paper Watchdog Thread",
            "Dimension-Data-IO-Worker-\\d+",
            "Folia Region Scheduler Thread #\\d+",
            "Region shutdown thread",
            "luckperms-scheduler",
            "OkHttp .+",
            "spark-.+",
            "bStats-Metrics",
            "pool-8-thread-1",
        ).map { Regex(it) }

        private val SERVER_FRAMES = listOf(
            "net.minecraft.",
            "io.papermc.",
            "org.bukkit.",
            "org.spigotmc.",
            "ca.spottedleaf.",
            "com.mojang.",
            "me.lucko.spark.",
            "net.luckperms.",
        )

        /**
         * The packages of surf-api and of the libraries it relocates into its own, such as
         * `dev.slne.surf.redis.shaded.io.netty`.
         */
        private val SURF_FRAMES = listOf("dev.slne.")

        private val JDK_FRAMES = listOf("java.", "jdk.", "sun.")

        /**
         * Finds the server process and the `jcmd` of the JDK that runs it, or returns `null` when
         * either is missing.
         */
        fun attach(server: PaperServer, javaLauncher: Path): ThreadDumps? {
            val jcmd = listOf("jcmd.exe", "jcmd")
                .map { javaLauncher.resolveSibling(it) }
                .firstOrNull { it.exists() } ?: return null
            val children = ProcessHandle.current()
                .descendants()
                .map { it.pid() }
                .toList()
                .toSet()
            val jar = server.directory.serverJarName
            val listing = runJcmd(jcmd, "-l") ?: return null
            val pid = listing.lineSequence()
                .filter { line -> jar in line }
                .map { line -> line.substringBefore(' ').toLongOrNull() }
                .firstOrNull { it != null && it in children } ?: return null

            return ThreadDumps(jcmd, pid, server)
        }

        /**
         * Runs [jcmd] with [arguments] and returns its output, or `null` when it exits with an
         * error or does not finish within [DUMP_TIMEOUT].
         *
         * The output goes to a file, so a command that fills its pipe cannot outlast the timeout.
         */
        private fun runJcmd(jcmd: Path, vararg arguments: String): String? {
            val output = Files.createTempFile("surf-tour-jcmd", ".txt")

            try {
                val process = ProcessBuilder(jcmd.toString(), *arguments)
                    .redirectErrorStream(true)
                    .redirectOutput(output.toFile())
                    .start()

                if (!process.waitFor(DUMP_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                    process.destroyForcibly()
                    return null
                }

                if (process.exitValue() != 0) return null

                return output.readText()
            } finally {
                output.deleteIfExists()
            }
        }

        private fun parseThreads(dump: String): List<DumpedThread> {
            val threads = mutableListOf<DumpedThread>()
            var header: MatchResult? = null
            var frames = mutableListOf<String>()

            fun finishThread() {
                val current = header ?: return

                threads += DumpedThread(
                    current.groupValues[1],
                    current.groupValues[2].isNotEmpty(),
                    frames,
                )
            }

            for (line in dump.lineSequence()) {
                val start = THREAD_HEADER.find(line)

                if (start != null) {
                    finishThread()
                    header = start
                    frames = mutableListOf()
                } else {
                    val frame = FRAME.find(line)

                    if (frame != null) {
                        frames += frame.groupValues[1]
                    }
                }
            }

            finishThread()

            return threads
        }
    }
}
