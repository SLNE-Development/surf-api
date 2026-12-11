package dev.slne.surf.api.inventory.framework.view.settings.align

/**
 * Encapsulates the geometric parameters of the inventory title container area
 * used by [TextAlignment.calculateShift].
 *
 * The width of the text itself comes from `ViewFontMetrics.measure`.
 *
 * @property leftShift the base pixel offset from the very left edge of the rendering canvas
 *   to the left edge of the title container area
 * @property padding horizontal padding (in pixels) applied on each side within the container
 * @property containerWidth the total usable pixel width of the title container area
 * @see TextAlignment
 */
data class TextAlignmentOptions(
    val leftShift: Int,
    val padding: Int,
    val containerWidth: Int,
)
