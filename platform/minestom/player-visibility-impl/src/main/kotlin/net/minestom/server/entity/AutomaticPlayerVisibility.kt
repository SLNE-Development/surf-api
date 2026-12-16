package net.minestom.server.entity

/**
 * Shows and hides players to a viewer through Minestom's view engine.
 *
 * Lives in Minestom's entity package because the view engine is package-private. It applies the
 * target's viewable rule only, so a caller outside the player visibility feature would bypass the
 * viewer rule and the limit; the object is internal for that reason.
 */
internal object AutomaticPlayerVisibility {

    fun withViewerLock(viewer: Player, action: () -> Unit) {
        synchronized(viewer.viewEngine) {
            action()
        }
    }

    fun targetAllows(target: Player, viewer: Player): Boolean {
        return target.isAutoViewable && target.viewEngine.viewableOption.predicate(viewer)
    }

    fun show(target: Player, viewer: Player) {
        if (
            !viewer.autoViewEntities() ||
            !target.isActive ||
            target.isRemoved ||
            target.instance !== viewer.instance ||
            !targetAllows(target, viewer) ||
            target.isViewer(viewer)
        ) {
            return
        }

        val addition = checkNotNull(target.viewEngine.viewableOption.addition) {
            "The viewable option of ${target.username} has no addition callback"
        }

        addition.accept(viewer)

        val vehicle = target.vehicle

        if (vehicle != null && vehicle.isViewer(viewer) && target.isViewer(viewer)) {
            viewer.sendPacket(vehicle.passengersPacket)
        }
    }

    fun hide(target: Player, viewer: Player) {
        if (!target.isViewer(viewer)) return

        var isManual = false

        target.viewEngine.forManuals { player ->
            if (player === viewer) {
                isManual = true
            }
        }

        if (isManual) return

        val removal = checkNotNull(target.viewEngine.viewableOption.removal) {
            "The viewable option of ${target.username} has no removal callback"
        }

        removal.accept(viewer)
    }
}
