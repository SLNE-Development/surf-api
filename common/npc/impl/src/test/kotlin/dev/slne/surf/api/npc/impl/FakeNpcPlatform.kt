package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcAnimation
import dev.slne.surf.api.npc.NpcLocation
import dev.slne.surf.api.npc.impl.body.NpcBodies
import net.kyori.adventure.key.Key
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.floor

data class FakeItem(var type: String)

data class FakeChunk(val worldKey: Key, val x: Int, val z: Int)

val NpcLocation.fakeChunk: FakeChunk
    get() = FakeChunk(worldKey, floor(x / 16).toInt(), floor(z / 16).toInt())

/**
 * A server in memory. A task waits until a test runs it, and runs on the thread of that test. As
 * on a server, a spawn loads the chunk of the body.
 *
 * [violations] records every broken rule: an entity touched by a task that does not own it, two
 * calls for one NPC at the same time, and a spawn before the old body was removed.
 */
class FakeNpcPlatform : NpcPlatform {

    var isAvailable = true

    @Volatile
    var isSpawnRefused = false

    val missingWorlds = ConcurrentHashMap.newKeySet<Key>()

    var isSchedulingBroken = false

    /**
     * Whether the thread of a location runs a task before [execute] returns.
     */
    var isTaskRunAtOnce = false

    var afterChunkRead: () -> Unit = {}

    var duringSpawn: () -> Unit = {}

    var duringApply: () -> Unit = {}

    val spawned = CopyOnWriteArrayList<FakeNpcBody>()
    val violations = CopyOnWriteArrayList<String>()
    val spawnAttempts = AtomicInteger()
    val repairPeriods = CopyOnWriteArrayList<Int>()

    private val tasks = ConcurrentLinkedQueue<() -> Unit>()
    private val repeatingTasks = CopyOnWriteArrayList<() -> Unit>()
    private val loadedChunks = ConcurrentHashMap.newKeySet<FakeChunk>()
    private val busyNpcs = ConcurrentHashMap.newKeySet<ManagedNpc>()
    private val owner = ThreadLocal<Any>()
    private val isRetiring = ThreadLocal.withInitial { false }
    private var tickCount = 0

    val liveBodies: List<FakeNpcBody>
        get() = spawned.filter { !it.isRemoved && !it.isGone }

    val pendingTasks: Int
        get() = tasks.size

    fun load(location: NpcLocation) {
        loadedChunks.add(location.fakeChunk)
    }

    fun load(location: NpcLocation, bodies: NpcBodies) {
        load(location)

        val chunk = location.fakeChunk
        bodies.chunkLoaded(chunk.worldKey, chunk.x, chunk.z)
    }

    /**
     * Unloads the chunk and removes the entities in it, as a platform does.
     */
    fun unload(location: NpcLocation) {
        val chunk = location.fakeChunk
        loadedChunks.remove(chunk)

        for (body in liveBodies) {
            if (body.shown.location.fakeChunk == chunk) {
                body.vanish()
            }
        }
    }

    fun runNextTask(): Boolean {
        val task = tasks.poll() ?: return false
        task()

        return true
    }

    fun runTasks() {
        while (runNextTask()) {
            continue
        }
    }

    /**
     * Runs the repeating tasks once, without the tasks that they queue.
     */
    fun runRepeatingTasks() {
        for (task in repeatingTasks) {
            task()
        }
    }

    fun tick(ticks: Int) {
        repeat(ticks) {
            tickCount++

            if (tickCount % REPAIR_PERIOD == 0) {
                runRepeatingTasks()
            }

            runTasks()
        }
    }

    fun ownedBy(newOwner: Any, task: () -> Unit) {
        val previous = owner.get()
        owner.set(newOwner)

        try {
            task()
        } finally {
            owner.set(previous)
        }
    }

    fun isOwnedBy(expected: Any): Boolean = owner.get() == expected

    /**
     * Runs a retired callback, in which a server allows neither scheduling nor access to the world.
     */
    fun retiring(callback: () -> Unit) {
        isRetiring.set(true)

        try {
            callback()
        } finally {
            isRetiring.set(false)
        }
    }

    fun checkNotRetiring(call: String) {
        if (isRetiring.get()) {
            violations.add("$call in a retired callback")
        }
    }

    fun enqueue(task: () -> Unit) {
        tasks.add(task)
    }

    fun exclusively(npc: ManagedNpc, action: () -> Unit) {
        if (!busyNpcs.add(npc)) {
            violations.add("two calls at once for ${npc.name}")
        }

        Thread.yield()
        action()
        busyNpcs.remove(npc)
    }

    override fun requireAvailable() {
        check(isAvailable) { "This server has no NPC support." }
    }

    override fun copyItem(item: Any): Any {
        return (item as FakeItem).copy()
    }

    override fun isChunkLoaded(location: NpcLocation): Boolean {
        checkNotRetiring("chunk read")
        val isLoaded = location.fakeChunk in loadedChunks
        afterChunkRead()

        return isLoaded
    }

    override fun execute(location: NpcLocation, task: () -> Unit): Boolean {
        checkNotRetiring("scheduling")
        check(!isSchedulingBroken) { "The server cannot schedule." }
        if (location.worldKey in missingWorlds) return false

        val ownedTask = { ownedBy(location.fakeChunk, task) }
        if (isTaskRunAtOnce) {
            onAnotherThread(ownedTask)
        } else {
            enqueue(ownedTask)
        }

        return true
    }

    override fun spawn(npc: ManagedNpc, state: NpcState): NpcBody? {
        if (!isOwnedBy(state.location.fakeChunk)) {
            violations.add("spawn of ${npc.name} outside of the thread of its chunk")
        }
        spawnAttempts.incrementAndGet()
        if (isSpawnRefused) return null
        load(state.location)

        val body = FakeNpcBody(this, npc, state)
        exclusively(npc) {
            duringSpawn()
            if (spawned.any { it.npc === npc && !it.isRemoved }) {
                violations.add("spawn of ${npc.name} before its old body was removed")
            }
            spawned.add(body)
        }

        return body
    }

    override fun scheduleRepeating(periodTicks: Int, task: () -> Unit) {
        repairPeriods.add(periodTicks)
        repeatingTasks.add(task)
    }

    private companion object {
        const val REPAIR_PERIOD = 20
    }
}

class FakeNpcBody(
    private val platform: FakeNpcPlatform,
    val npc: ManagedNpc,
    spawnedState: NpcState,
) : NpcBody {

    @Volatile
    var shown = spawnedState
        private set

    @Volatile
    var isRemoved = false
        private set

    /**
     * Whether something else removed the entities.
     */
    @Volatile
    var isGone = false
        private set

    @Volatile
    var isMoved = false

    @Volatile
    var isUnreadable = false

    val changes = CopyOnWriteArrayList<NpcStateChange>()
    val animations = CopyOnWriteArrayList<NpcAnimation>()

    private val pending = ConcurrentHashMap.newKeySet<PendingTask>()

    override val isIntact: Boolean
        get() {
            check(!isUnreadable) { "The body cannot be read." }

            return !isRemoved && !isGone && !isMoved
        }

    fun vanish() {
        isGone = true

        for (task in pending) {
            if (pending.remove(task)) {
                platform.retiring(task.retired)
            }
        }
    }

    override fun execute(task: () -> Unit, retired: () -> Unit): Boolean {
        platform.checkNotRetiring("scheduling")
        check(!platform.isSchedulingBroken) { "The server cannot schedule." }
        if (isRemoved || isGone) return false

        val pendingTask = PendingTask(task, retired)
        pending.add(pendingTask)

        platform.enqueue {
            if (pending.remove(pendingTask)) {
                platform.ownedBy(this, task)
            }
        }

        return true
    }

    override fun apply(change: NpcStateChange) {
        if (!platform.isOwnedBy(this)) {
            platform.violations.add("apply for ${npc.name} outside of the thread of its body")
        }

        platform.exclusively(npc) {
            platform.duringApply()
            changes.add(change)
            shown = change.state
        }
    }

    override fun play(animation: NpcAnimation) {
        animations.add(animation)
    }

    override fun remove() {
        platform.checkNotRetiring("removal")
        val spawnedAt = shown.location
        val goneAt = if (spawnedAt.worldKey in platform.missingWorlds) npc.location else spawnedAt
        val isOwned = platform.isOwnedBy(this) || isGone && platform.isOwnedBy(goneAt.fakeChunk)
        if (!isOwned) {
            platform.violations.add("remove for ${npc.name} outside of the thread of its body")
        }

        platform.exclusively(npc) { isRemoved = true }
    }

    private class PendingTask(val task: () -> Unit, val retired: () -> Unit)
}

val SPAWN = NpcLocation(worldKey = Key.key("overworld"), x = 0.5, y = 64.0, z = 0.5)

fun onAnotherThread(action: () -> Unit) {
    thread(block = action).join()
}
