package dev.slne.surf.api.messages.minimessage

import dev.slne.surf.api.common.font.toSmallCaps
import dev.slne.surf.api.messages.Colors
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.tag.Modifying
import net.kyori.adventure.text.minimessage.tag.Tag
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags

/**
 * Holds a preconfigured [MiniMessage] instance with custom color tags and prefix support for the
 * Surf API.
 *
 * This object provides a centralized MiniMessage parser that includes custom tags for consistent
 * color theming throughout the application. All custom tags are registered at initialization and
 * map to predefined colors from [Colors].
 *
 * The tags below are *added* to MiniMessage's standard set, so everything vanilla MiniMessage
 * understands still works. Use this instance rather than `MiniMessage.miniMessage()` everywhere:
 * the vanilla one has none of these tags, so they are rendered as literal text.
 *
 * [stylingOnlyMiniMessage] is the restricted counterpart for text that players write.
 *
 * ## Available Custom Tags
 *
 * ### Color Tags
 * - `<primary>` - Primary theme color
 * - `<secondary>` - Secondary theme color
 * - `<info>` - Information message color
 * - `<note>` - Note color
 * - `<success>` - Success message color
 * - `<warning>` - Warning message color
 * - `<error>` - Error message color
 * - `<variable_key>` - Variable key color
 * - `<variable_value>` - Variable value color
 * - `<spacer>` - Spacer color
 * - `<dark_spacer>` - Dark spacer color
 * - `<prefix_color>` - Prefix text color
 *
 * ### Text Tag
 * - `<small>` - Renders its content in small caps. Case is not preserved; see
 *   [dev.slne.surf.api.common.font.toSmallCaps].
 *
 * ### Prefix Tag
 * The `<prefix>` tag is a self-closing tag that inserts a predefined prefix component.
 * It supports optional types:
 * - `<prefix>` - Default prefix
 * - `<prefix:info>` - Info prefix
 * - `<prefix:success>` - Success prefix
 * - `<prefix:warning>` - Warning prefix
 * - `<prefix:error>` - Error prefix
 *
 * @see Colors
 */
object SurfMiniMessageHolder {
    private val colorTags = TagResolver.resolver(
        mapOf(
            "primary" to Colors.PRIMARY,
            "secondary" to Colors.SECONDARY,
            "info" to Colors.INFO,
            "note" to Colors.NOTE,
            "success" to Colors.SUCCESS,
            "warning" to Colors.WARNING,
            "error" to Colors.ERROR,
            "variable_key" to Colors.VARIABLE_KEY,
            "variable_value" to Colors.VARIABLE_VALUE,
            "spacer" to Colors.SPACER,
            "dark_spacer" to Colors.DARK_SPACER,
            "prefix_color" to Colors.PREFIX_COLOR,
        ).map { (name, color) -> TagResolver.resolver(name, colorTag(color)) },
    )

    private val smallTag = TagResolver.resolver("small") { _, _ -> SmallCapsTag() }

    private val prefixTag = TagResolver.resolver("prefix") { queue, context ->
        val prefix = when (val type = queue.peek()?.lowerValue()) {
            null -> Colors.PREFIX
            "info" -> Colors.INFO_PREFIX
            "success" -> Colors.SUCCESS_PREFIX
            "warning" -> Colors.WARNING_PREFIX
            "error" -> Colors.ERROR_PREFIX
            else -> throw context.newException("Unknown prefix type: $type", queue)
        }

        Tag.selfClosingInserting(prefix)
    }

    private val minimessage = MiniMessage.builder()
        .editTags { tagBuilder -> tagBuilder.resolvers(colorTags, prefixTag, smallTag) }
        .build()

    private val stylingOnlyMinimessage = MiniMessage.builder()
        .tags(
            TagResolver.resolver(
                StandardTags.color(),
                StandardTags.decorations(),
                StandardTags.gradient(),
                StandardTags.rainbow(),
                StandardTags.transition(),
                StandardTags.reset(),
                StandardTags.shadowColor(),
                StandardTags.pride(),
                colorTags,
                smallTag,
            ),
        )
        .build()

    /**
     * Creates a color styling tag for the given [TextColor].
     *
     * @param color The text color to apply
     * @return A [Tag] that applies the color styling
     */
    private fun colorTag(color: TextColor) = Tag.styling { it.color(color) }

    /**
     * Returns the preconfigured [MiniMessage] instance.
     *
     * @return The MiniMessage parser with custom Surf API tags
     */
    fun miniMessage(): MiniMessage = minimessage

    /**
     * Returns the [MiniMessage] instance that resolves styling tags only.
     *
     * It resolves the standard color, decoration, shadow color, gradient, rainbow, transition,
     * pride and reset tags plus the Surf color tags and `<small>`. Every other tag, `<click>`,
     * `<hover>`, `<insert>`, `<font>`, `<prefix>` and `<newline>` included, stays literal text.
     * Use it for input that a player writes.
     *
     * @return The MiniMessage parser that resolves styling tags only
     */
    fun stylingOnlyMiniMessage(): MiniMessage = stylingOnlyMinimessage

    private class SmallCapsTag : Modifying {
        override fun apply(current: Component, depth: Int): Component {
            if (current is TextComponent) {
                return current.content(current.content().toSmallCaps())
                    .children(emptyList())
            }

            return current.children(emptyList())
        }
    }
}

/**
 * Convenience property for accessing the preconfigured [MiniMessage] instance.
 *
 * @see SurfMiniMessageHolder
 */
val miniMessage get() = SurfMiniMessageHolder.miniMessage()

/**
 * Convenience property for accessing the [MiniMessage] instance that resolves styling tags only.
 *
 * @see SurfMiniMessageHolder.stylingOnlyMiniMessage
 */
val stylingOnlyMiniMessage: MiniMessage get() = SurfMiniMessageHolder.stylingOnlyMiniMessage()