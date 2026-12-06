@file:OptIn(NmsUseWithCaution::class)

package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsItemBridge
import dev.slne.surf.api.spring.SpringComponent

/**
 * `set-max-stack-size <material> <size>`: sets the default maximum stack size of the item through
 * surf-api's item bridge, and replies the maximum a new stack of it reports, or `rejected` when
 * the bridge refuses the size.
 */
@SpringComponent
class SetMaxStackSizeProbe(private val bridge: SurfPaperNmsItemBridge) : ProbeAction {

    override val name = "set-max-stack-size"

    override suspend fun run(arguments: List<String>): String {
        val (materialName, size) = arguments
        val type = checkNotNull(material(materialName).asItemType()) { "no item $materialName" }
        val maxStackSize = size.toInt()

        try {
            bridge.setDefaultMaxStackSize(type, maxStackSize)
        } catch (_: IllegalArgumentException) {
            return "rejected"
        }

        return "${type.createItemStack().maxStackSize}"
    }
}
