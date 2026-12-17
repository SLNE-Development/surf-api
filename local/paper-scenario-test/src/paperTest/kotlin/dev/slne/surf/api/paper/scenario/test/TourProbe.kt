package dev.slne.surf.api.paper.scenario.test

/**
 * Shows [player] a sidebar with [title], the shared line [line] and a static line, and returns its
 * id.
 */
internal fun Probe.createSidebar(player: String, title: String, line: String): String {
    return request("sidebar-create", player, title, line)
}

internal fun Probe.setSidebarLine(sidebarId: String, line: String) {
    request("sidebar-set-line", sidebarId, line)
}

/**
 * Closes the sidebar and returns whether it reports itself closed.
 */
internal fun Probe.closeSidebar(sidebarId: String): Boolean {
    return request("sidebar-close", sidebarId).toBooleanStrict()
}

/**
 * Spawns an armor stand next to [player] and returns its entity id.
 */
internal fun Probe.spawnStand(player: String): Int = request("spawn-stand", player).toInt()

internal fun Probe.glowEntity(player: String, entityId: Int, color: String) {
    request("glow-entity", player, entityId, color)
}

internal fun Probe.unglowEntity(player: String, entityId: Int) {
    request("unglow-entity", player, entityId)
}

internal fun Probe.glowBlock(player: String, position: BlockPosition, color: String) {
    request("glow-block", player, position.x, position.y, position.z, color)
}

internal fun Probe.unglowBlock(player: String, position: BlockPosition) {
    request("unglow-block", player, position.x, position.y, position.z)
}

/**
 * The material name of the block at [position].
 */
internal fun Probe.blockType(world: String, position: BlockPosition): String {
    return request("block-type", world, position.x, position.y, position.z)
}

/**
 * Builds a piston at [position] that pushes a stone block east of it, which holds [value] in its
 * block data.
 */
internal fun Probe.pushWithPiston(world: String, position: BlockPosition, value: String) {
    request("piston-push", world, position.x, position.y, position.z, value)
}

/**
 * Sets the game mode of [player], such as `CREATIVE`.
 */
internal fun Probe.setGameMode(player: String, mode: String) {
    request("game-mode", player, mode)
}

/**
 * Runs a block on each dispatcher of the plugin and returns the words the probe replied.
 */
internal fun Probe.checkDispatchers(player: String): Map<String, String> {
    return request("dispatchers", player)
        .split(' ')
        .associate { word -> word.substringBefore('=') to word.substringAfter('=') }
}

internal fun Probe.showDialog(player: String, kind: String) {
    request("dialog-show", player, kind)
}

/**
 * Builds an item with the item DSL into [slot] and returns what the item holds.
 */
internal fun Probe.giveDslItem(player: String, slot: Int): String {
    return request("item-dsl", player, slot)
}

/**
 * Skips [ticks] ticks of time in [world] smoothly and returns the probe's reply.
 */
internal fun Probe.skipTime(world: String, ticks: Int): String {
    return request("skip-time", world, ticks)
}

internal fun Probe.worlds(): List<String> = request("worlds").split(',')

/**
 * Teleports [player] into [world] and returns the name of the world the player is in.
 */
internal fun Probe.teleportToWorld(player: String, world: String, position: BlockPosition): String {
    return request("teleport-world", player, world, position.x, position.y, position.z)
}

/**
 * Switches the tour's packet listener `on` or `off`, or only reads its `counts`, and returns them
 * as `suggestions=<n> messages=<n>`.
 */
internal fun Probe.packetListener(operation: String): String {
    return request("packet-listener", operation)
}

internal fun Probe.sendText(player: String, text: String) {
    request("send-text", player, text)
}

internal fun Probe.addTourName(name: String) {
    request("tour-name", name)
}

internal fun Probe.tourState(): Map<String, String> {
    return request("tour-state")
        .split(' ')
        .associate { word -> word.substringBefore('=') to word.substringAfter('=', "") }
}
