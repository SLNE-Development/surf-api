package dev.slne.surf.api.velocity.server

import org.junit.jupiter.api.Test
import kotlin.io.path.Path
import kotlin.io.path.readLines
import kotlin.reflect.full.declaredMembers
import kotlin.test.assertEquals

class VelocityCtdListTest {

    @Test
    fun `VELOCITY-CTD lists every member of VelocityCtd and no other`() {
        val members = VelocityCtd::class.declaredMembers
            .map { member -> member.name }
            .toSortedSet()
        val entries = Path("../VELOCITY-CTD.md")
            .readLines()
            .filter { line -> line.startsWith("### ") }
            .map { line -> line.removeSurrounding("### `", "`") }
            .toSortedSet()

        assertEquals(members, entries)
    }
}
