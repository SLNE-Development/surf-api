package dev.slne.surf.api.messages.adventure

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class ComponentExtensionTest {

    @Test
    fun `appendNewline with an amount returns the builder so calls chain`() {
        val built = Component.text()
            .append(Component.text("a"))
            .appendNewline(2)
            .append(Component.text("b"))
            .build()

        assertEquals("a\n\nb", built.plain())
    }

    @Test
    fun `appendNewline with zero appends nothing and still returns the builder`() {
        val builder: TextComponent.Builder = Component.text()

        val returned: TextComponent.Builder = builder.appendNewline(0)

        assertSame(builder, returned)
        assertEquals(emptyList(), builder.build().children())
    }
}
