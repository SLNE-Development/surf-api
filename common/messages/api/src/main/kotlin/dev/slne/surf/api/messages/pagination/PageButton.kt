package dev.slne.surf.api.messages.pagination

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.Style

/**
 * Navigation button of a pagination footer.
 *
 * The renderer merges [enabledStyle] or [disabledStyle] over the style of [label], so the state
 * style wins where both set the same property.
 *
 * @property label text of the button
 * @property enabledStyle style of the button when its target page exists
 * @property disabledStyle style of the button when its target page does not exist
 */
class PageButton(
    val label: Component,
    val enabledStyle: Style,
    val disabledStyle: Style,
)
