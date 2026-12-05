package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.shared.internal.nms.NmsVersion
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class NmsVersionResolverTest {

    @Test
    fun `a server older than every supported version fails and names the oldest one`() {
        val failure = assertFailsWith<IllegalStateException> {
            NmsVersionResolver.resolve("1.21.11")
        }

        assertContains(failure.message.orEmpty(), "1.21.11")
        assertContains(failure.message.orEmpty(), NmsVersion.V26_1.versionPrefix)
    }

    @Test
    fun `a server newer than every supported version resolves to the newest one`() {
        assertSame(NmsVersion.V26_3, NmsVersionResolver.resolve("26.4"))
    }
}
