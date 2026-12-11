package dev.slne.surf.api.messages

import kotlin.test.Test
import kotlin.test.assertEquals

class DefaultFontInfoTest {

    @Test
    fun `closing parenthesis is spelled correctly`() {
        assertEquals("RIGHT_PARENTHESIS", DefaultFontInfo.getDefaultFontInfo(')').name)
    }
}
