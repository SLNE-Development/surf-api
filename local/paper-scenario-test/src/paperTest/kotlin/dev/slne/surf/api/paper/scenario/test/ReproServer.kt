package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.ProbeProtocol
import dev.slne.surf.api.paper.scenario.probe.ReproJournal
import dev.slne.surf.api.paper.server.harness.BrokerContainers
import dev.slne.surf.api.paper.server.harness.PaperServer
import dev.slne.surf.api.paper.server.harness.PaperServerInputs
import dev.slne.surf.api.paper.server.harness.ServerDirectory
import org.junit.jupiter.api.Assumptions.abort
import java.nio.file.Path
import kotlin.io.path.deleteIfExists
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists

/**
 * A running server with surf-api and the probe plugin for one reproduction scenario, its brokers,
 * and the bots connected to it.
 *
 * Unlike [ScenarioServer] it lives in a server directory of its own, so the plugin data a
 * reproduction leaves behind never reaches another scenario, and it can stop, start and read the
 * server directory.
 */
class ReproServer private constructor(
    val server: PaperServer,
    private val brokers: BrokerContainers,
) : AutoCloseable {

    val probe = Probe(server)

    private val bots = mutableListOf<Bot>()

    /**
     * The folder of the server process, which holds the world and the plugin data.
     */
    val directory: Path get() = server.directory.path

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

    /**
     * Starts the server again on the same world after [stop].
     */
    fun start() {
        server.start()
        server.awaitStarted()
    }

    /**
     * Stops the server normally, as the `stop` command does.
     */
    fun stop() {
        server.stop()
    }

    override fun close() {
        for (bot in bots) {
            bot.close()
        }

        server.stop()
        brokers.close()
    }

    companion object {

        private const val WORLD = "world"

        private val PROPERTIES = mapOf(
            "level-name" to WORLD,
            "level-type" to "minecraft:flat",
            "generate-structures" to "false",
            "difficulty" to "peaceful",
            "max-players" to "20",
            "motd" to "surf-api reproduction",
        )

        private val INTERESTING = listOf(
            "surf-paper-api",
            "SurfScenarioProbe",
            ProbeProtocol.MARKER,
            "PluginContextException",
            "UnsatisfiedDependencyException",
            "LoadConfigException",
            "SerializationConfigException",
            "NoClassDefFoundError",
        )

        /**
         * Assembles the server in the folder [name] of the build's work directory on a fresh world
         * and with fresh plugin data, starts its brokers and the server, and waits until it
         * finished starting.
         */
        fun start(name: String): ReproServer {
            val inputs = PaperServerInputs.fromSystemProperties()
            val serverFolder = inputs.workDir.resolve(name)

            deletePluginData(serverFolder)

            val directory = ServerDirectory.assemble(
                serverFolder,
                inputs.serverJar(),
                inputs.thirdPartyPlugins() + inputs.pluginJars(),
                properties = PROPERTIES,
                freshWorld = true,
            )
            val brokers = BrokerContainers.start()
            val server = PaperServer(
                directory = directory,
                javaLauncher = inputs.javaLauncher,
                jvmArgs = inputs.jvmArgs,
                environment = brokers.environment,
                interesting = INTERESTING,
            )
            val scenario = ReproServer(server, brokers)

            try {
                scenario.start()
            } catch (failure: Throwable) {
                scenario.close()
                throw failure
            }

            return scenario
        }

        /**
         * Aborts the test class unless the build runs a SurfCanvas jar, so a finding that only
         * regionised servers have is not run on Paper.
         */
        fun abortUnlessSurfCanvas() {
            val serverJar = System.getProperty("surf.paperServerTest.serverJar").orEmpty()

            if ("canvas" !in serverJar.lowercase()) {
                abort<Nothing>("This finding needs a regionised server: run it on SurfCanvas.")
            }
        }

        /**
         * Deletes what the probe left in the folder of an earlier run: its plugin data and its
         * journal. The data of the other plugins stays, because LuckPerms downloads its libraries
         * into it.
         */
        @OptIn(kotlin.io.path.ExperimentalPathApi::class)
        private fun deletePluginData(serverFolder: Path) {
            val probeData = serverFolder.resolve("plugins").resolve(PROBE_PLUGIN)

            if (probeData.exists()) {
                probeData.deleteRecursively()
            }

            serverFolder.resolve(ReproJournal.FILE).deleteIfExists()
        }

        private const val PROBE_PLUGIN = "SurfScenarioProbe"
    }
}
