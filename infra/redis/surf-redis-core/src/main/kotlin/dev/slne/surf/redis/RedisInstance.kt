package dev.slne.surf.redis

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.surfBean
import dev.slne.surf.redis.RedisInstance.Companion.GLOBAL_EXECUTOR_TIMEOUT_MILLIS
import dev.slne.surf.redis.config.redisConfig
import dev.slne.surf.redis.internal.SharedRedissonClientRegistry
import io.netty.channel.MultiThreadIoEventLoopGroup
import io.netty.util.concurrent.GlobalEventExecutor
import reactor.core.scheduler.Scheduler
import reactor.core.scheduler.Schedulers
import java.io.InputStream
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Process-wide Redis networking: the Netty event loop, the Redisson executor, the Reactor
 * schedulers and the platform information the Redis modules need.
 *
 * The implementation is a lazy bean of surf-api's root context, created on the first read of
 * [instance], so a process that never uses Redis never starts a thread. Creating it starts the
 * event loop and the schedulers; [disable] stops them for good, and an instance cannot be
 * restarted afterwards.
 *
 * Only the surf-api runtimes implement it. Plugins and other programs reach Redis through a
 * runtime's `RedisApi` beans.
 */
@InternalSurfApi
abstract class RedisInstance {
    val eventLoopGroup: MultiThreadIoEventLoopGroup
    val redissonExecutorService: ExecutorService

    init {
        val contextClassLoader = Thread.currentThread().contextClassLoader

        try {
            Thread.currentThread().contextClassLoader = this.javaClass.classLoader
            val nettyThreadFactory = Thread.ofPlatform()
                .name("redisson-netty-thread-", 0)
                .uncaughtExceptionHandler { thread, throwable ->
                    log.atSevere()
                        .withCause(throwable)
                        .log(
                            "Uncaught exception in Redisson Netty thread (%s): %s",
                            thread.name,
                            throwable,
                        )
                }
                .factory()

            val redissonThreadFactory = Thread.ofVirtual()
                .name("redisson-virtual-thread-executor-", 0)
                .uncaughtExceptionHandler { thread, throwable ->
                    log.atSevere()
                        .withCause(throwable)
                        .log(
                            "Uncaught exception in Redisson virtual thread executor (%s): %s",
                            thread.name,
                            throwable,
                        )
                }
                .factory()

            eventLoopGroup = MultiThreadIoEventLoopGroup(
                16,
                nettyThreadFactory,
                TransportInfo.instance.ioHandlerFactory,
            )
            redissonExecutorService = Executors.newThreadPerTaskExecutor(redissonThreadFactory)
        } finally {
            Thread.currentThread().contextClassLoader = contextClassLoader
        }

        log.atInfo()
            .log(
                "Enabling Redis networking using %s transport with Redisson %s",
                TransportInfo.instance.transportString,
                RedisConstants.REDISSON_VERSION,
            )
    }

    val streamPollScheduler: Scheduler = Schedulers.newBoundedElastic(
        8,
        Schedulers.DEFAULT_BOUNDED_ELASTIC_QUEUESIZE,
        "surf-redis-stream-poll",
        60,
        true,
    )

    val ttlRefreshScheduler: Scheduler = Schedulers.newParallel("surf-redis-ttl-refresh", 2)

    /**
     * Handles stream batches and snapshots, which invokes listeners, on [redissonExecutorService].
     *
     * A listener must not run on a Netty event loop: one that disconnects its `RedisApi` there
     * waits for replies that only that event loop can read.
     */
    val listenerScheduler: Scheduler = Schedulers.fromExecutor(redissonExecutorService)

    abstract val dataPath: Path

    /**
     * Opens the Redis configuration file now instead of on the first connection.
     */
    fun load() {
        redisConfig
    }

    fun disable() {
        log.atInfo()
            .log("Disabling Redis networking")

        shutdownSharedRedissonClients()
        streamPollScheduler.dispose()
        ttlRefreshScheduler.dispose()
        eventLoopGroup.shutdownGracefully().syncUninterruptibly()

        redissonExecutorService.shutdown()

        if (!redissonExecutorService.awaitTermination(5, TimeUnit.SECONDS)) {
            redissonExecutorService.shutdownNow()
        }

        awaitGlobalExecutorIdle()
    }

    /**
     * Waits until Netty's `GlobalEventExecutor` thread has ended, for at most
     * [GLOBAL_EXECUTOR_TIMEOUT_MILLIS], and logs a warning when it is still running afterwards.
     *
     * Shutting the event loop group down starts that non-daemon thread to complete the termination
     * futures. It ends after one idle second, so without the wait it outlives the disable and can
     * delay the exit of the JVM. When Netty's global executor never started a thread,
     * `awaitInactivity` throws [IllegalStateException]; there is nothing to wait for and the
     * exception is ignored.
     */
    private fun awaitGlobalExecutorIdle() {
        try {
            val hasEnded = GlobalEventExecutor.INSTANCE.awaitInactivity(
                GLOBAL_EXECUTOR_TIMEOUT_MILLIS,
                TimeUnit.MILLISECONDS,
            )

            if (!hasEnded) {
                log.atWarning()
                    .log(
                        "Netty's global executor thread was still running %d ms after the " +
                            "Redis networking stopped",
                        GLOBAL_EXECUTOR_TIMEOUT_MILLIS,
                    )
            }
        } catch (_: IllegalStateException) {
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()

            log.atWarning()
                .log("Interrupted while waiting for Netty's global executor thread to end")
        }
    }

    private fun shutdownSharedRedissonClients() {
        val leaked = try {
            SharedRedissonClientRegistry.instance.shutdownAll()
        } catch (failure: Throwable) {
            log.atWarning()
                .withCause(failure)
                .log("Failed to shut down shared Redisson clients while disabling Redis networking")

            return
        }

        if (leaked.isEmpty()) return

        log.atWarning()
            .log(
                "%d shared Redisson client(s) were still in use while disabling Redis networking; " +
                    "their owners never disconnected their RedisApi: %s",
                leaked.size,
                leaked,
            )
    }

    fun getResourceAsStream(name: String): InputStream? = javaClass.getResourceAsStream(name)

    abstract fun tryExtractPluginNameFromClass(clazz: Class<*>): String

    @InternalSurfApi
    companion object {
        private val log = logger()

        private const val GLOBAL_EXECUTOR_TIMEOUT_MILLIS = 5_000L

        /**
         * The root context's instance, created on first access.
         */
        val instance by surfBean<RedisInstance>()
    }
}
