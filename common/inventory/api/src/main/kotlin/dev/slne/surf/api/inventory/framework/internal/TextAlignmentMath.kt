package dev.slne.surf.api.inventory.framework.internal

import dev.slne.surf.api.shared.api.util.InternalSurfApi

/**
 * Shared pixel math behind the per-platform `TextAlignment` enums.
 *
 * All functions operate on plain integers describing the geometry of the inventory title
 * container area (see the platform `TextAlignmentOptions`), so the alignment formulas live in
 * exactly one place.
 *
 * This is internal infrastructure — use the platform `TextAlignment` enum instead.
 */
@InternalSurfApi
object TextAlignmentMath {

    /**
     * Pixel shift that places text at the left edge of the container area.
     *
     * @param leftShift the base pixel offset of the container area
     * @param padding horizontal padding applied on each side within the container
     */
    fun leftAlignedShift(leftShift: Int, padding: Int): Int = leftShift + padding

    /**
     * Pixel shift that places a run of [textWidth] pixels at the right edge of the container area.
     *
     * @param textWidth the rendered pixel width of the text, as measured by
     *   `ViewFontMetrics.measure`
     * @param leftShift the base pixel offset of the container area
     * @param padding horizontal padding applied on each side within the container
     * @param containerWidth the total usable pixel width of the container area
     */
    fun rightAlignedShift(
        textWidth: Int,
        leftShift: Int,
        padding: Int,
        containerWidth: Int,
    ): Int {
        val usableWidth = containerWidth - (padding * 2)
        val freeSpace = usableWidth - textWidth

        return leftShift + freeSpace + padding
    }

    /**
     * Pixel shift that centers a run of [textWidth] pixels horizontally within the container area.
     *
     * The free space is halved with [Math.floorDiv] so that a title wider than the container (which
     * yields a negative free space) overflows evenly instead of being biased to one side by
     * truncation towards zero. An odd free space leaves the extra pixel on the right, the way the
     * client centres text itself.
     *
     * @param textWidth the rendered pixel width of the text, as measured by
     *   `ViewFontMetrics.measure`
     * @param leftShift the base pixel offset of the container area
     * @param padding horizontal padding applied on each side within the container
     * @param containerWidth the total usable pixel width of the container area
     */
    fun centerAlignedShift(
        textWidth: Int,
        leftShift: Int,
        padding: Int,
        containerWidth: Int,
    ): Int {
        val usableWidth = containerWidth - (padding * 2)
        val freeSpace = usableWidth - textWidth

        return leftShift + Math.floorDiv(freeSpace, 2) + padding
    }
}
