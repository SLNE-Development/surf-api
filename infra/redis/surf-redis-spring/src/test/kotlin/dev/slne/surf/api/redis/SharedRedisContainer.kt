package dev.slne.surf.api.redis

import org.testcontainers.containers.GenericContainer
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/**
 * The Redis server of every test class in this module.
 *
 * The Redis configuration is read once per JVM, so all test classes must reach the same server.
 * The container starts on first use and stops with the JVM.
 */
internal object SharedRedisContainer {
    private const val REDIS_PORT = 6379

    private val container: GenericContainer<*> by lazy {
        GenericContainer("redis:7-alpine")
            .withExposedPorts(REDIS_PORT)
            .also { redis -> redis.start() }
    }

    /**
     * Writes `redis/config.yml` into [dataDirectory] so that an application started there connects
     * to the container.
     */
    fun writeConfig(dataDirectory: Path) {
        val folder = dataDirectory.resolve("redis").createDirectories()
        folder.resolve("config.yml").writeText(
            "host: ${container.host}\nport: ${container.getMappedPort(REDIS_PORT)}\n",
        )
    }
}
