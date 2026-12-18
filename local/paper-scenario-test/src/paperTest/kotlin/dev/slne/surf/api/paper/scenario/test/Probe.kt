package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.ProbeProtocol
import dev.slne.surf.api.paper.server.harness.PaperServer
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/**
 * The test's side of the probe plugin: sends requests to the server console and reads the replies
 * and events from its log.
 *
 * Each request carries an id of its own, so a reply is never mistaken for the reply to an earlier
 * request, also across restarts of the server.
 */
class Probe(private val server: PaperServer) {

    private val requestIds = AtomicInteger()

    /**
     * Runs the probe action [action] with [arguments] and returns its reply, or fails with the
     * probe's error.
     */
    fun request(action: String, vararg arguments: Any): String {
        val requestId = requestIds.incrementAndGet()
        val from = server.mark()
        val reply = "${ProbeProtocol.REPLY} $requestId "
        val error = "${ProbeProtocol.ERROR} $requestId "

        server.sendConsoleCommand(
            listOf(ProbeProtocol.COMMAND, requestId, action, *arguments).joinToString(" "),
        )

        val description = "the probe's answer to request $requestId ($action)"
        val line = server.awaitLine(description, from = from) { logged ->
            reply in logged || error in logged
        }

        if (error in line) {
            server.fail("The probe could not answer '$action': ${line.substringAfter(error)}")
        }

        return line.substringAfter(reply).trim()
    }

    /**
     * The player's inventory as the server sees it.
     */
    fun inventory(player: String): InventoryReport {
        return InventoryReport.parse(request("inventory", player))
    }

    /**
     * Polls the player's inventory until it matches [expectation], and returns the matching report.
     *
     * Bot actions reach the server asynchronously, so a report right after an action may still
     * show the state before it.
     */
    fun awaitInventory(
        player: String,
        description: String,
        expectation: (InventoryReport) -> Boolean,
    ): InventoryReport {
        val deadline = System.nanoTime() + AWAIT_TIMEOUT.toNanos()
        var report = inventory(player)

        while (!expectation(report)) {
            if (System.nanoTime() > deadline) {
                server.fail("$player's inventory never showed $description. Last report: $report")
            }

            Thread.sleep(POLL.toMillis())
            report = inventory(player)
        }

        return report
    }

    /**
     * Puts [amount] of [material] into [slot] of the player's inventory.
     */
    fun give(player: String, slot: Int, material: String, amount: Int) {
        request("give", player, slot, material, amount)
    }

    /**
     * Puts one [material] into [slot] of the player's inventory whose persistent data container
     * holds [pdcKey], such as `surfscenarioprobe:marked`.
     */
    fun giveMarked(player: String, slot: Int, material: String, pdcKey: String) {
        request("give", player, slot, material, 1, pdcKey)
    }

    /**
     * Teleports the player to the centre of the block at [position].
     */
    fun teleport(player: String, position: BlockPosition) {
        request("teleport", player, position.x, position.y, position.z)
    }

    /**
     * The block position of the player's feet.
     */
    fun position(player: String): BlockPosition = blockPosition(request("position", player))

    /**
     * Sets a block of [material] within the player's reach and returns its position.
     */
    fun place(player: String, material: String): BlockPosition {
        return blockPosition(request("place", player, material))
    }

    /**
     * Kills the player.
     */
    fun kill(player: String) {
        request("kill", player)
    }

    /**
     * The name and unique id of the server's first world, which identify it across restarts.
     */
    fun world(): String = request("world")

    /**
     * The dropped items within [radius] blocks of the position, as `MATERIAL:amount`, sorted.
     */
    fun items(world: String, position: BlockPosition, radius: Int): List<String> {
        val reply = request("items", world, position.x, position.y, position.z, radius)

        return if (reply == NONE) emptyList() else reply.split(',')
    }

    /**
     * Sets the block at [position] to [material], loading its chunk if needed.
     */
    fun setBlock(world: String, position: BlockPosition, material: String) {
        request("set-block", world, position.x, position.y, position.z, material)
    }

    /**
     * The highest block Y of each x/z column in [columns], computed by `computeHighestYBlock` on
     * an async thread, in the order of [columns].
     */
    fun highestY(world: String, columns: List<Pair<Int, Int>>): List<Int> {
        val coordinates = columns.flatMap { (x, z) -> listOf(x, z) }
        val reply = request("highest-y", world, *coordinates.toTypedArray())

        return reply.split(',').map(String::toInt)
    }

    /**
     * Stores [value], one word, in the persistent data container of the block at [position]
     * through surf-api's block PDC.
     */
    fun storeBlockData(world: String, position: BlockPosition, value: String) {
        request("store-block-data", world, position.x, position.y, position.z, value)
    }

    /**
     * The value [storeBlockData] stored for the block at [position], or `null`.
     */
    fun blockData(world: String, position: BlockPosition): String? {
        val reply = request("block-data", world, position.x, position.y, position.z)

        return reply.takeUnless { it == NONE }
    }

    /**
     * The keys in the persistent data container of the chunk holding [position], as
     * `namespace:key`, sorted.
     */
    fun chunkDataKeys(world: String, position: BlockPosition): List<String> {
        val reply = request("chunk-data-keys", world, position.x, position.y, position.z)

        return if (reply == NONE) emptyList() else reply.split(',')
    }

    /**
     * Creates an explosion of [power] without a source entity at the centre of the block at
     * [position]; it breaks blocks but sets no fire.
     */
    fun explode(world: String, position: BlockPosition, power: Float) {
        request("explode", world, position.x, position.y, position.z, power)
    }

    /**
     * Registers a packet lore handler that shows [line], one word, below the lore of every item
     * whose persistent data container holds [pdcKey].
     */
    fun registerLoreHandler(pdcKey: String, line: String) {
        request("lore-handler", pdcKey, line)
    }

    /**
     * Shows the player a started multi-location visualizer with a point at each of [points], and
     * returns the visualizer's id.
     */
    fun visualize(player: String, points: List<BlockPosition>): String {
        val coordinates = points.flatMap { point -> listOf(point.x, point.y, point.z) }

        return request("visualize", player, *coordinates.toTypedArray())
    }

    /**
     * Removes the point at [point] from the visualizer [visualizerId] that [visualize] created.
     */
    fun removeVisualPoint(visualizerId: String, point: BlockPosition) {
        request("remove-visual-point", visualizerId, point.x, point.y, point.z)
    }

    /**
     * Waits for the probe's event line of [kind] for [player], logged at or after line [from] of
     * the current server run.
     *
     * @return the event's detail, such as the type of an opened inventory
     */
    fun awaitEvent(kind: String, player: String, from: Int = 0): String {
        val line = server.awaitLine("the probe event '$kind' for $player", from = from) { logged ->
            eventWords(logged)?.take(2) == listOf(kind, player)
        }

        return checkNotNull(eventWords(line)).drop(2).joinToString(" ")
    }

    private fun blockPosition(reply: String): BlockPosition {
        val (x, y, z) = reply.split(' ').map(String::toInt)

        return BlockPosition(x, y, z)
    }

    private fun eventWords(line: String): List<String>? {
        if (ProbeProtocol.EVENT !in line) return null

        return line.substringAfter(ProbeProtocol.EVENT)
            .trim()
            .split(' ')
    }

    private companion object {

        const val NONE = "none"

        val AWAIT_TIMEOUT: Duration = Duration.ofSeconds(10)

        val POLL: Duration = Duration.ofMillis(100)
    }
}

/**
 * A player's inventory as the probe reported it.
 *
 * @property slots the non-empty slots, by slot index, as `MATERIAL:amount`
 * @property cursor the item on the cursor as `MATERIAL:amount`, or `AIR`
 * @property view the Bukkit type of the open inventory, `CRAFTING` when no container is open
 */
data class InventoryReport(
    val heldSlot: Int,
    val cursor: String,
    val view: String,
    val slots: Map<Int, String>,
) {

    companion object {

        /**
         * Reads the reply of the probe's `inventory` action.
         */
        fun parse(reply: String): InventoryReport {
            val fields = reply.split(' ').associate { field ->
                field.substringBefore('=') to field.substringAfter('=')
            }
            val slots = fields.getValue("slots")
                .split(',')
                .filter { it != "none" }
                .associate { slot -> slot.substringBefore(':').toInt() to slot.substringAfter(':') }

            return InventoryReport(
                heldSlot = fields.getValue("held").toInt(),
                cursor = fields.getValue("cursor"),
                view = fields.getValue("view"),
                slots = slots,
            )
        }
    }
}
