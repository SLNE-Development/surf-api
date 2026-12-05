package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.spring.SpringComponent
import dev.slne.surf.redis.RedisApi
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * What the shutdown tour keeps running: a scheduled task that writes a heartbeat into a Redis sync
 * value every [HEARTBEAT_MILLIS] ms, and a Redis sync set of names.
 *
 * Present only when the server runs with the environment variable `SURF_SCENARIO_TOUR`, so the
 * other scenarios never connect the probe to Redis.
 */
@ConditionalOnProperty(name = ["surf.scenario.tour"])
@SpringComponent
class TourShutdownState(redis: RedisApi) {

    private val heartbeat = redis.createSyncValue<Long>("surf-scenario-tour-heartbeat", 0L)
    private val names = redis.createSyncSet<String>("surf-scenario-tour-names")
    private val beats = AtomicLong()

    @Scheduled(fixedDelay = HEARTBEAT_MILLIS, timeUnit = TimeUnit.MILLISECONDS)
    suspend fun beat() {
        heartbeat.setAndAwait(beats.incrementAndGet())
    }

    suspend fun add(name: String) {
        names.addAndAwait(name)
    }

    /**
     * The task's beat count, the heartbeat read from Redis, the local names and the names read from
     * Redis, as `beats=<n> remote=<n> names=<name,...> remoteNames=<name,...>`.
     */
    suspend fun describe(): String {
        val remoteNames = names.snapshotRemote().sorted().joinToString(",")

        return "beats=${beats.get()} remote=${heartbeat.getRemote()} " +
            "names=${names.snapshot().sorted().joinToString(",")} remoteNames=$remoteNames"
    }

    companion object {
        const val HEARTBEAT_MILLIS = 500L
    }
}

/**
 * `tour-name <name>`: adds the name to the tour's Redis sync set.
 */
@ConditionalOnProperty(name = ["surf.scenario.tour"])
@SpringComponent
class TourNameProbe(private val state: TourShutdownState) : ProbeAction {

    override val name = "tour-name"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            state.add(arguments.single())

            "ok"
        }
    }
}

/**
 * `tour-state`: what [TourShutdownState.describe] reports.
 */
@ConditionalOnProperty(name = ["surf.scenario.tour"])
@SpringComponent
class TourStateProbe(private val state: TourShutdownState) : ProbeAction {

    override val name = "tour-state"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) { state.describe() }
    }
}
